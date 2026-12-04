//! The JSON API for the phone apps (REQ-API-001), described in
//! docs/api-v1.md. Every answer comes from the same functions the web
//! pages use, so an app sees exactly what the same person sees in the
//! browser: their libraries, without what they hid, one copy of each
//! duplicate group.
//!
//! The login middleware in web.rs accepts only a Bearer token under
//! /api/ (never the browser's cookie), so a page on another site cannot
//! make these requests with someone's session (REQ-AUTH-004).

use std::sync::LazyLock;

use axum::extract::{Extension, Path as UrlPath, Query, State};
use axum::http::{header, HeaderMap, StatusCode};
use axum::response::{IntoResponse, Response};
use axum::routing::{get, put};
use axum::{Json, Router};
use serde::{Deserialize, Serialize};
use serde_json::json;

use crate::auth::{LoginError, Viewer};
use crate::index;
use crate::web::{self, person, scope, AppState};

/// The API version this server speaks.
pub const VERSION: u32 = 1;

/// Logins exchanged with the provider at the same time, at most: the
/// session route is open to anyone, and each call costs a request to the
/// provider.
static EXCHANGES: LazyLock<tokio::sync::Semaphore> =
    LazyLock::new(|| tokio::sync::Semaphore::new(4));

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/info", get(info))
        .route(
            "/session",
            axum::routing::post(session_new).delete(session_end),
        )
        .route("/me", get(me))
        .route("/timeline", get(timeline))
        .route("/items/{id}", get(item))
        .route("/items/{id}/fav", put(fav_on).delete(fav_off))
        .route("/favourites", get(favourites))
        .route("/search", get(search))
        .route("/people", get(people))
        .route("/people/{id}/items", get(person_items))
        .route("/albums", get(albums))
        .route("/albums/{id}/items", get(album_items))
        .fallback(|| async { error(StatusCode::NOT_FOUND, "no such route") })
}

/// `{"error": msg}` with `status`.
pub fn error(status: StatusCode, msg: &str) -> Response {
    let mut r = (status, Json(json!({ "error": msg }))).into_response();
    r.headers_mut().insert(
        header::CACHE_CONTROL,
        header::HeaderValue::from_static("no-store"),
    );
    r
}

fn failed<E: std::fmt::Display>(e: E) -> Response {
    tracing::error!("api: {e:#}");
    error(StatusCode::INTERNAL_SERVER_ERROR, "internal error")
}

fn ok<T: Serialize>(v: T) -> Response {
    let mut r = Json(v).into_response();
    r.headers_mut().insert(
        header::CACHE_CONTROL,
        header::HeaderValue::from_static("no-store"),
    );
    r
}

/// An item as the apps see it (docs/api-v1.md "Items").
#[derive(Debug, Serialize, Deserialize, PartialEq)]
pub struct ApiItem {
    pub id: u64,
    pub library: String,
    pub taken: String,
    pub date_estimated: bool,
    pub kind: &'static str,
    pub width: u32,
    pub height: u32,
    pub duration_ms: Option<u64>,
    pub fav: bool,
    pub live: Option<String>,
    pub copies: usize,
    pub thumb: String,
    pub full: String,
}

/// Items with what only their records hold: whether a HEIC has a JPEG
/// preview, and a Live Photo's clip.
async fn api_items(st: &AppState, items: Vec<index::Item>) -> anyhow::Result<Vec<ApiItem>> {
    let idx = st.index.clone();
    tokio::task::spawn_blocking(move || {
        let mut out = Vec::with_capacity(items.len());
        for it in items {
            let rec = idx.locate(it.id)?;
            let preview = rec.as_ref().is_some_and(|r| r.preview);
            let live = rec.as_ref().and_then(|r| r.live);
            out.push(ApiItem {
                id: it.id,
                library: it.label,
                taken: it
                    .taken_local
                    .get(..19)
                    .unwrap_or(&it.taken_local)
                    .to_string(),
                date_estimated: crate::media::DateSource::is_weak(&it.date_source),
                kind: if it.video_ms.is_some() {
                    "video"
                } else {
                    "photo"
                },
                width: it.width,
                height: it.height,
                duration_ms: it.video_ms,
                fav: it.fav,
                live: live.filter(|_| it.live).map(|c| format!("original/{c}")),
                copies: it.copies,
                thumb: format!("thumb/{}?h={}", it.id, it.hash),
                full: if preview && it.video_ms.is_none() {
                    format!("preview/{}", it.id)
                } else {
                    format!("original/{}", it.id)
                },
            });
        }
        anyhow::Ok(out)
    })
    .await?
}

async fn items_answer(st: &AppState, items: Vec<index::Item>) -> Response {
    match api_items(st, items).await {
        Ok(v) => ok(json!({ "items": v })),
        Err(e) => failed(e),
    }
}

/// GET /api/v1/info: what the app needs before signing in.
async fn info(State(st): State<AppState>) -> Response {
    let login = st
        .auth
        .as_ref()
        .and_then(|a| a.app_login())
        .map(|(issuer, a)| {
            json!({
                "issuer": issuer,
                "client_id": a.client_id,
                "redirect_uri": a.redirect_uri,
                "scopes": ["openid", "profile", "email"],
            })
        });
    ok(json!({
        "app": "lichtbild",
        "version": env!("CARGO_PKG_VERSION"),
        "api": VERSION,
        "name": st.instance_name.as_deref().unwrap_or("lichtbild"),
        "url": st.auth.as_ref().map(|a| a.public_url()),
        "login": login,
    }))
}

#[derive(Deserialize)]
struct NewSession {
    code: String,
    code_verifier: String,
    nonce_salt: String,
}

/// POST /api/v1/session: exchange the app's code for an API token.
async fn session_new(State(st): State<AppState>, body: axum::body::Bytes) -> Response {
    let Some(auth) = st.auth.clone() else {
        return error(StatusCode::NOT_FOUND, "this server has no login");
    };
    if body.len() > 8 * 1024 {
        return error(StatusCode::PAYLOAD_TOO_LARGE, "body too large");
    }
    let Ok(b) = serde_json::from_slice::<NewSession>(&body) else {
        return error(
            StatusCode::BAD_REQUEST,
            "expected code, code_verifier and nonce_salt",
        );
    };
    let Ok(_permit) = EXCHANGES.try_acquire() else {
        return error(StatusCode::TOO_MANY_REQUESTS, "too many logins at once");
    };
    match auth
        .app_session(&b.code, &b.code_verifier, &b.nonce_salt)
        .await
    {
        Ok((token, name, expires)) => ok(json!({
            "token": token, "name": name, "expires": expires,
        })),
        Err(LoginError::BadRequest(field)) => {
            error(StatusCode::BAD_REQUEST, &format!("malformed {field}"))
        }
        Err(LoginError::UnknownState) => error(StatusCode::BAD_REQUEST, "unknown login"),
        Err(LoginError::InvalidToken(e)) => {
            tracing::warn!("app login: not accepted: {e}");
            error(StatusCode::UNAUTHORIZED, "login not accepted")
        }
        Err(LoginError::NotAPerson) => error(StatusCode::FORBIDDEN, "no library for this account"),
        Err(LoginError::Provider(e)) => {
            tracing::error!("app login: provider: {e:#}");
            error(
                StatusCode::BAD_GATEWAY,
                "the login service could not be reached",
            )
        }
    }
}

/// DELETE /api/v1/session: sign this token out.
async fn session_end(State(st): State<AppState>, headers: HeaderMap) -> Response {
    let (Some(auth), Some(token)) = (st.auth.as_ref(), bearer(&headers)) else {
        return StatusCode::NO_CONTENT.into_response();
    };
    match auth.logout(&token) {
        Ok(()) => StatusCode::NO_CONTENT.into_response(),
        Err(e) => failed(e),
    }
}

/// The token of an `Authorization: Bearer <token>` header.
pub fn bearer(h: &HeaderMap) -> Option<String> {
    let v = h.get(header::AUTHORIZATION)?.to_str().ok()?;
    let (scheme, token) = v.split_once(' ')?;
    let token = token.trim();
    (scheme.eq_ignore_ascii_case("bearer") && !token.is_empty() && token.len() <= 256)
        .then(|| token.to_string())
}

/// GET /api/v1/me
async fn me(Extension(viewer): Extension<Viewer>) -> Response {
    ok(json!({ "name": viewer.name, "libraries": viewer.labels }))
}

#[derive(Deserialize)]
struct TimelineQuery {
    who: Option<String>,
    kind: Option<String>,
    before: Option<String>,
    id: Option<u64>,
}

/// Items per timeline page.
const PAGE: usize = 240;

/// GET /api/v1/timeline
async fn timeline(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    Query(q): Query<TimelineQuery>,
) -> Response {
    let who = q.who.unwrap_or_else(|| web::default_who(&viewer));
    let Some(labels) = scope(&viewer, &who) else {
        return error(StatusCode::NOT_FOUND, "no such library");
    };
    let kind = match q.kind.as_deref() {
        None | Some("") => None,
        Some("photo") => Some(false),
        Some("video") => Some(true),
        Some(_) => return error(StatusCode::BAD_REQUEST, "kind: photo or video"),
    };
    if q.before.as_ref().is_some_and(|b| b.len() > 40) {
        return error(StatusCode::BAD_REQUEST, "before: too long");
    }
    let before = q.before.zip(q.id);
    let res =
        web::timeline_data(&st, &person(&viewer), labels, before, kind, PAGE + 1, false).await;
    let mut items = match res {
        Ok((items, _)) => items,
        Err(e) => return failed(e),
    };
    let more = items.len() > PAGE;
    items.truncate(PAGE);
    let next = items
        .last()
        .filter(|_| more)
        .map(|it| json!({ "before": it.taken_local, "id": it.id }));
    match api_items(&st, items).await {
        Ok(v) => ok(json!({ "items": v, "next": next })),
        Err(e) => failed(e),
    }
}

/// GET /api/v1/items/{id}
async fn item(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    UrlPath(id): UrlPath<u64>,
) -> Response {
    let idx = st.index.clone();
    let me = person(&viewer);
    let v2 = viewer.clone();
    let res = tokio::task::spawn_blocking(move || -> anyhow::Result<Option<index::Item>> {
        let Some(rec) = idx.locate(id)?.filter(|r| v2.may_see(&r.label)) else {
            return Ok(None);
        };
        let favs = idx.favs(&me)?;
        Ok(Some(index::Item {
            id,
            label: rec.label.clone(),
            taken_local: rec.taken_local.clone(),
            date_source: rec.date_source.clone(),
            thumb_ok: rec.thumb == "ok",
            hash: rec.hash.clone(),
            width: rec.width,
            height: rec.height,
            video_ms: rec.video.as_ref().map(|v| v.duration_ms),
            copies: 1,
            fav: favs.contains(&id),
            live: rec.live.is_some(),
        }))
    })
    .await;
    let it = match res {
        Ok(Ok(Some(it))) => it,
        Ok(Ok(None)) => return error(StatusCode::NOT_FOUND, "no such item"),
        Ok(Err(e)) => return failed(e),
        Err(e) => return failed(e),
    };
    let pos = match st.positions.get(&st.index) {
        Ok(p) => p.get(&id).cloned(),
        Err(e) => return failed(e),
    };
    let place = pos
        .as_ref()
        .and_then(|p| st.places.as_deref()?.nearest(p.lat, p.lon))
        .map(|n| n.label);
    let estimated = pos
        .as_ref()
        .is_some_and(|p| !matches!(p.how, crate::place::How::Recorded));
    let mut v = match api_items(&st, vec![it]).await {
        Ok(v) => v,
        Err(e) => return failed(e),
    };
    ok(json!({
        "item": v.pop(),
        "place": place,
        "lat": pos.as_ref().map(|p| p.lat),
        "lon": pos.as_ref().map(|p| p.lon),
        "estimated_place": estimated,
    }))
}

async fn set_fav(st: AppState, viewer: Viewer, id: u64, on: bool) -> Response {
    let idx = st.index.clone();
    let me = person(&viewer);
    let res = tokio::task::spawn_blocking(move || -> anyhow::Result<bool> {
        let Some(rec) = idx.locate(id)? else {
            return Ok(false);
        };
        if !viewer.may_see(&rec.label) {
            return Ok(false);
        }
        idx.set_fav(&me, id, on)?;
        Ok(true)
    })
    .await;
    match res {
        Ok(Ok(true)) => StatusCode::NO_CONTENT.into_response(),
        Ok(Ok(false)) => error(StatusCode::NOT_FOUND, "no such item"),
        Ok(Err(e)) => failed(e),
        Err(e) => failed(e),
    }
}

/// PUT /api/v1/items/{id}/fav
async fn fav_on(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    UrlPath(id): UrlPath<u64>,
) -> Response {
    set_fav(st, viewer, id, true).await
}

/// DELETE /api/v1/items/{id}/fav
async fn fav_off(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    UrlPath(id): UrlPath<u64>,
) -> Response {
    set_fav(st, viewer, id, false).await
}

/// GET /api/v1/favourites
async fn favourites(State(st): State<AppState>, Extension(viewer): Extension<Viewer>) -> Response {
    match web::favourites_data(&st, &person(&viewer), viewer.labels.clone()).await {
        Ok((items, _)) => items_answer(&st, items).await,
        Err(e) => failed(e),
    }
}

#[derive(Deserialize)]
struct SearchQuery {
    q: Option<String>,
    who: Option<String>,
    kind: Option<String>,
}

/// GET /api/v1/search
async fn search(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    Query(sq): Query<SearchQuery>,
) -> Response {
    let q: String = sq.q.unwrap_or_default().chars().take(200).collect();
    let who = sq.who.unwrap_or_else(|| web::default_who(&viewer));
    let Some(labels) = scope(&viewer, &who) else {
        return error(StatusCode::NOT_FOUND, "no such library");
    };
    let kind = match sq.kind.as_deref() {
        None | Some("") => None,
        Some("photo") => Some(false),
        Some("video") => Some(true),
        Some(_) => return error(StatusCode::BAD_REQUEST, "kind: photo or video"),
    };
    let found = match web::search_data(&st, &viewer, &q, labels.clone(), kind).await {
        Ok(f) => f,
        Err(e) => return failed(e),
    };
    let (items, looks) = match found {
        web::Searched::Favourites => {
            match web::favourites_data(&st, &person(&viewer), labels).await {
                Ok((items, _)) => (items, Vec::new()),
                Err(e) => return failed(e),
            }
        }
        web::Searched::Person(pid) => match person_photos(&st, &viewer, pid).await {
            Ok(Some(items)) => (items, Vec::new()),
            Ok(None) => (Vec::new(), Vec::new()),
            Err(e) => return failed(e),
        },
        web::Searched::Found((hits, looks, _)) => {
            let favs = match fav_set(&st, &viewer).await {
                Ok(f) => f,
                Err(e) => return failed(e),
            };
            let to_item = |id: u64, r: &index::Record| index::Item {
                id,
                label: r.label.clone(),
                taken_local: r.taken_local.clone(),
                date_source: r.date_source.clone(),
                thumb_ok: r.thumb == "ok",
                hash: r.hash.clone(),
                width: r.width,
                height: r.height,
                video_ms: r.video.as_ref().map(|v| v.duration_ms),
                copies: 1,
                fav: favs.contains(&id),
                live: r.live.is_some(),
            };
            (
                hits.iter().map(|(h, r)| to_item(h.id, r)).collect(),
                looks.iter().map(|(id, r)| to_item(*id, r)).collect(),
            )
        }
    };
    let (items, looks) = match (api_items(&st, items).await, api_items(&st, looks).await) {
        (Ok(a), Ok(b)) => (a, b),
        (Err(e), _) | (_, Err(e)) => return failed(e),
    };
    ok(json!({ "items": items, "looks": looks }))
}

async fn fav_set(st: &AppState, viewer: &Viewer) -> anyhow::Result<std::collections::HashSet<u64>> {
    let idx = st.index.clone();
    let me = person(viewer);
    tokio::task::spawn_blocking(move || idx.favs(&me)).await?
}

/// The photos of a person the viewer may see; None when there are none
/// (a name with no photo the viewer may see does not exist for them).
async fn person_photos(
    st: &AppState,
    viewer: &Viewer,
    pid: u64,
) -> anyhow::Result<Option<Vec<index::Item>>> {
    let (idx, people) = (st.index.clone(), st.people.clone());
    let labels = viewer.labels.clone();
    let me = person(viewer);
    tokio::task::spawn_blocking(move || {
        if idx.person(pid)?.is_none() {
            return Ok(None);
        }
        let (items, _) =
            web::photos_of(&idx, &people, &labels, &me, crate::people::Who::Person(pid))?;
        Ok((!items.is_empty()).then_some(items))
    })
    .await?
}

/// GET /api/v1/people: the named people the viewer has photos of.
async fn people(State(st): State<AppState>, Extension(viewer): Extension<Viewer>) -> Response {
    let (named, _, _, _) = match web::people_data(&st, &viewer).await {
        Ok(x) => x,
        Err(e) => return failed(e),
    };
    let people: Vec<serde_json::Value> = named
        .into_iter()
        .filter_map(|(href, name, photos, cover)| {
            let id: u64 = href.strip_prefix("person/")?.parse().ok()?;
            Some(json!({
                "id": id,
                "name": name,
                "photos": photos,
                "face": cover.map(|(i, k)| format!("face/{i}/{k}")),
            }))
        })
        .collect();
    ok(json!({ "people": people }))
}

/// GET /api/v1/people/{id}/items
async fn person_items(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    UrlPath(pid): UrlPath<u64>,
) -> Response {
    match person_photos(&st, &viewer, pid).await {
        Ok(Some(items)) => items_answer(&st, items).await,
        Ok(None) => error(StatusCode::NOT_FOUND, "no such person"),
        Err(e) => failed(e),
    }
}

/// GET /api/v1/albums
async fn albums(State(st): State<AppState>, Extension(viewer): Extension<Viewer>) -> Response {
    let rows = match web::albums_data(&st, &viewer).await {
        Ok(r) => r,
        Err(e) => return failed(e),
    };
    let me = person(&viewer);
    let albums: Vec<serde_json::Value> = rows
        .into_iter()
        .map(|(id, a, n, cover)| {
            json!({
                "id": id,
                "name": a.name,
                "items": n,
                "cover": cover.map(|(i, _)| i),
                "mine": a.owner == me,
                "shared": a.shared,
            })
        })
        .collect();
    ok(json!({ "albums": albums }))
}

/// GET /api/v1/albums/{id}/items
async fn album_items(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    UrlPath(album): UrlPath<u64>,
) -> Response {
    let labels = viewer.labels.clone();
    match web::album_data(&st, &viewer, album, labels).await {
        Ok(Some((_, items, _))) => items_answer(&st, items).await,
        Ok(None) => error(StatusCode::NOT_FOUND, "no such album"),
        Err(e) => failed(e),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_a_bearer_header_is_a_token() {
        let mut h = HeaderMap::new();
        assert_eq!(bearer(&h), None);
        h.insert(header::AUTHORIZATION, "Bearer abc".parse().unwrap());
        assert_eq!(bearer(&h).as_deref(), Some("abc"));
        h.insert(header::AUTHORIZATION, "bearer  abc ".parse().unwrap());
        assert_eq!(bearer(&h).as_deref(), Some("abc"));
        h.insert(header::AUTHORIZATION, "Basic abc".parse().unwrap());
        assert_eq!(bearer(&h), None);
        h.insert(header::AUTHORIZATION, "Bearer ".parse().unwrap());
        assert_eq!(bearer(&h), None);
        let long = format!("Bearer {}", "a".repeat(300));
        h.insert(header::AUTHORIZATION, long.parse().unwrap());
        assert_eq!(bearer(&h), None);
    }
}
