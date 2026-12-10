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
        .route("/albums", get(albums).post(album_new))
        .route("/albums/{id}/items", get(album_items).post(album_add))
        .route("/home", get(home))
        .route("/months", get(months))
        .route("/recent", get(recent))
        .route("/days", get(days))
        .route("/trips", get(trips))
        .route("/events", get(events))
        .route("/countries", get(countries))
        .route("/items/{id}/hidden", put(hide_on).delete(hide_off))
        .route("/items/fav", axum::routing::post(fav_many))
        .route("/items/hidden", axum::routing::post(hide_many))
        .route("/hidden", get(hidden))
        .route(
            "/albums/{id}",
            axum::routing::patch(album_change).delete(album_delete),
        )
        .route("/albums/{id}/remove", axum::routing::post(album_remove))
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

/// What the viewer's details panel shows about one item, besides the item.
#[derive(Default)]
struct Details {
    taken_offset: Option<String>,
    date_source: String,
    exif: Vec<(&'static str, String)>,
    things: Vec<(String, usize)>,
    text: Vec<String>,
    transcript: Vec<(f32, f32, String)>,
    faces: Vec<serde_json::Value>,
    copies: usize,
}

/// GET /api/v1/items/{id}: the item with what the web viewer's panels
/// show: when and where, camera details, people, things, read text and
/// what was said.
async fn item(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    UrlPath(id): UrlPath<u64>,
) -> Response {
    let idx = st.index.clone();
    let me = person(&viewer);
    let v2 = viewer.clone();
    let (roots, max_file_bytes) = (st.roots.clone(), st.max_file_bytes);
    let (dups, people, vision) = (st.dups.clone(), st.people.clone(), st.vision_on);
    let res =
        tokio::task::spawn_blocking(move || -> anyhow::Result<Option<(index::Item, Details)>> {
            let Some(rec) = idx.locate(id)?.filter(|r| v2.may_see(&r.label)) else {
                return Ok(None);
            };
            let favs = idx.favs(&me)?;
            let mut d = Details {
                taken_offset: rec.taken_offset.clone(),
                date_source: rec.date_source.clone(),
                copies: dups.copies(id, &v2.labels).len().max(1),
                ..Default::default()
            };
            if rec.video.is_none() {
                d.exif = roots
                    .get(&rec.label)
                    .and_then(|root| {
                        crate::source::read_limited(
                            root,
                            &index::rel_from_bytes(&rec.rel),
                            max_file_bytes,
                        )
                        .ok()
                    })
                    .map(|b| crate::media::exif_details(&b))
                    .unwrap_or_default();
                if let (Some(raw), Ok(fixes)) =
                    (idx.raw_text(&rec.hash)?, idx.text_fixes(&rec.hash))
                {
                    let t = crate::fixes::apply_text(raw, &fixes);
                    d.text = t.lines.into_iter().map(|l| l.text).collect();
                }
                if vision {
                    let fixes = idx.fixes()?;
                    let objects = fixes.apply(&rec.hash, idx.raw_objects(&rec.hash)?);
                    for o in &objects {
                        let (_, one, _) = fixes.names(o.kind).unwrap_or(("?", "?", "?"));
                        match d.things.iter_mut().find(|(n, _)| n == one) {
                            Some((_, c)) => *c += 1,
                            None => d.things.push((one.to_string(), 1)),
                        }
                    }
                }
                if !people.is_empty() {
                    let all = idx.people()?;
                    let seen = web::seen_people_pub(&idx, &people, &v2)?;
                    for f in people.in_photo(&rec.hash) {
                        let person = match f.who {
                            crate::people::Who::Person(p) => {
                                all.iter().find(|(i, _)| *i == p).map(|(i, pp)| (*i, pp))
                            }
                            _ => None,
                        };
                        // Hidden people's faces are not listed (REQ-FACE-005).
                        if person.is_some_and(|(_, pp)| pp.hidden) {
                            continue;
                        }
                        let named =
                            person.filter(|(i, pp)| !pp.name.is_empty() && seen.contains(i));
                        d.faces.push(json!({
                            "face": format!("face/{id}/{}", f.key.1),
                            "key": f.key.1,
                            "person": named.map(|(i, _)| i),
                            "name": named.map(|(_, pp)| pp.name.clone()),
                            "confirmed": f.named,
                        }));
                    }
                }
            } else if let Some(t) = idx.transcript(&rec.hash)?.filter(|t| t.state == "ok") {
                d.transcript = t
                    .pieces
                    .into_iter()
                    .map(|p| (p.start, p.end, p.text))
                    .collect();
            }
            Ok(Some((record_item(id, &rec, &favs), d)))
        })
        .await;
    let (it, d) = match res {
        Ok(Ok(Some(x))) => x,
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
        "taken_offset": d.taken_offset,
        "date_source": d.date_source,
        "camera": d.exif.iter().map(|(k, v)| json!({ "label": k, "value": v })).collect::<Vec<_>>(),
        "things": d.things.iter().map(|(n, c)| json!({ "name": n, "count": c })).collect::<Vec<_>>(),
        "text": d.text,
        "transcript": d.transcript.iter().map(|(a, b, t)| json!({ "start": a, "end": b, "text": t })).collect::<Vec<_>>(),
        "faces": d.faces,
        "copies": d.copies,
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
            let to_item = |id: u64, r: &index::Record| record_item(id, r, &favs);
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

/// An item for a record, as the timeline would list it.
fn record_item(id: u64, r: &index::Record, favs: &std::collections::HashSet<u64>) -> index::Item {
    index::Item {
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
    }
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

/// A thumbnail path for an item and its hash.
fn thumb_path(id: u64, hash: &str) -> String {
    format!("thumb/{id}?h={hash}")
}

/// GET /api/v1/home: a card per library, "on this day" in earlier years
/// and today's birthdays, as on the web's home page.
async fn home(State(st): State<AppState>, Extension(viewer): Extension<Viewer>) -> Response {
    let (cards, otd, birthdays) = match web::home_data(&st, &viewer).await {
        Ok(x) => x,
        Err(e) => return failed(e),
    };
    let favs = match fav_set(&st, &viewer).await {
        Ok(f) => f,
        Err(e) => return failed(e),
    };
    let mut libraries = Vec::new();
    for c in cards {
        let latest = match api_items(&st, c.latest).await {
            Ok(v) => v,
            Err(e) => return failed(e),
        };
        libraries.push(json!({
            "who": c.who,
            "title": c.title,
            "count": c.count,
            "years": c.years.map(|(a, b)| [a, b]),
            "latest": latest,
        }));
    }
    let otd: Vec<index::Item> = otd
        .iter()
        .map(|(id, r)| record_item(*id, r, &favs))
        .collect();
    let on_this_day = match api_items(&st, otd).await {
        Ok(v) => v,
        Err(e) => return failed(e),
    };
    let mut bdays = Vec::new();
    for b in birthdays {
        let items = match api_items(&st, b.photos).await {
            Ok(v) => v,
            Err(e) => return failed(e),
        };
        bdays.push(json!({ "id": b.id, "name": b.name, "turns": b.turns, "items": items }));
    }
    ok(json!({ "libraries": libraries, "on_this_day": on_this_day, "birthdays": bdays }))
}

#[derive(Deserialize)]
struct MonthsQuery {
    who: Option<String>,
    kind: Option<String>,
}

fn parse_kind(k: Option<&str>) -> Result<Option<bool>, Box<Response>> {
    match k {
        None | Some("") => Ok(None),
        Some("photo") => Ok(Some(false)),
        Some("video") => Ok(Some(true)),
        Some(_) => Err(Box::new(error(
            StatusCode::BAD_REQUEST,
            "kind: photo or video",
        ))),
    }
}

/// GET /api/v1/months: every month of the timeline with how many items it
/// holds, newest first, for the app's date scrubber.
async fn months(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    Query(q): Query<MonthsQuery>,
) -> Response {
    let who = q.who.unwrap_or_else(|| web::default_who(&viewer));
    let Some(labels) = scope(&viewer, &who) else {
        return error(StatusCode::NOT_FOUND, "no such library");
    };
    let kind = match parse_kind(q.kind.as_deref()) {
        Ok(k) => k,
        Err(r) => return *r,
    };
    match web::timeline_data(&st, &person(&viewer), labels, None, kind, 0, true).await {
        Ok((_, months)) => {
            let m: Vec<serde_json::Value> = months
                .into_iter()
                .map(|(month, n)| json!({ "month": month, "items": n }))
                .collect();
            ok(json!({ "months": m }))
        }
        Err(e) => failed(e),
    }
}

/// GET /api/v1/recent: what the last scans brought in, in groups by the
/// day it was indexed, newest first.
async fn recent(State(st): State<AppState>, Extension(viewer): Extension<Viewer>) -> Response {
    let items = match web::recent_data(&st, &viewer).await {
        Ok(i) => i,
        Err(e) => return failed(e),
    };
    let mut groups: Vec<(Option<String>, Vec<index::Item>)> = Vec::new();
    for (it, added) in items {
        let day = web::added_day(added).and_then(|d| d.get(..10).map(str::to_string));
        match groups.last_mut() {
            Some((d, g)) if *d == day => g.push(it),
            _ => groups.push((day, vec![it])),
        }
    }
    let mut out = Vec::new();
    for (day, mut g) in groups {
        g.sort_by(|a, b| (&b.taken_local, b.id).cmp(&(&a.taken_local, a.id)));
        match api_items(&st, g).await {
            Ok(items) => out.push(json!({ "day": day, "items": items })),
            Err(e) => return failed(e),
        }
    }
    ok(json!({ "groups": out }))
}

#[derive(Deserialize)]
struct DaysApiQuery {
    who: Option<String>,
    from: Option<String>,
    to: Option<String>,
    md: Option<String>,
    day: Option<String>,
}

/// GET /api/v1/days: the items of one day (`day`), a run of days (`from`,
/// `to`: a trip or an event) or one day in every year (`md`, MM-DD).
async fn days(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    Query(q): Query<DaysApiQuery>,
) -> Response {
    let who = q.who.unwrap_or_else(|| web::default_who(&viewer));
    let Some(labels) = scope(&viewer, &who) else {
        return error(StatusCode::NOT_FOUND, "no such library");
    };
    let dq = match q.day {
        Some(d) => web::DaysQuery {
            from: Some(d.clone()),
            to: Some(d),
            ..Default::default()
        },
        None => web::DaysQuery {
            from: q.from,
            to: q.to,
            md: q.md,
            ..Default::default()
        },
    };
    if !dq.valid() {
        return error(
            StatusCode::BAD_REQUEST,
            "days: day=YYYY-MM-DD, from= and to=, or md=MM-DD",
        );
    }
    let (idx, dups, me) = (st.index.clone(), st.dups.clone(), person(&viewer));
    let res = tokio::task::spawn_blocking(move || -> anyhow::Result<Vec<index::Item>> {
        let hidden = idx.hidden(&me)?;
        let favs = idx.favs(&me)?;
        let mut items = web::day_items(&idx, &dups, &labels, &hidden, &dq, false)?;
        for it in &mut items {
            it.copies = dups.shown(it.id, &labels, &hidden).copies;
            it.fav = favs.contains(&it.id);
        }
        Ok(items)
    })
    .await;
    match res {
        Ok(Ok(items)) => items_answer(&st, items).await,
        Ok(Err(e)) => failed(e),
        Err(e) => failed(e),
    }
}

/// GET /api/v1/trips: runs of days away from home, newest first.
async fn trips(State(st): State<AppState>, Extension(viewer): Extension<Viewer>) -> Response {
    let (idx, dups, labels, me) = (
        st.index.clone(),
        st.dups.clone(),
        viewer.labels.clone(),
        person(&viewer),
    );
    let (pc, places) = (st.positions.clone(), st.places.clone());
    let res = tokio::task::spawn_blocking(move || -> anyhow::Result<Vec<serde_json::Value>> {
        let (trips, items) = web::trips_of(&idx, &dups, &labels, &me, &pc, places.as_deref())?;
        let hashes: std::collections::HashMap<u64, String> =
            items.into_iter().map(|(id, r)| (id, r.hash)).collect();
        Ok(trips
            .into_iter()
            .map(|t| {
                json!({
                    "from": t.start.to_string(),
                    "to": t.end.to_string(),
                    "places": t.places,
                    "items": t.items,
                    "cover": thumb_path(t.cover, hashes.get(&t.cover).map_or("", |h| h.as_str())),
                })
            })
            .collect())
    })
    .await;
    match res {
        Ok(Ok(t)) => ok(json!({ "trips": t })),
        Ok(Err(e)) => failed(e),
        Err(e) => failed(e),
    }
}

/// GET /api/v1/events: bursts of pictures at one time and place, newest
/// first, with up to three named people.
async fn events(State(st): State<AppState>, Extension(viewer): Extension<Viewer>) -> Response {
    let (idx, dups, people, v2) = (
        st.index.clone(),
        st.dups.clone(),
        st.people.clone(),
        viewer.clone(),
    );
    let (pc, places) = (st.positions.clone(), st.places.clone());
    let labels = viewer.labels.clone();
    let res = tokio::task::spawn_blocking(move || {
        web::events_of(
            &idx,
            &dups,
            &people,
            &v2,
            &pc,
            places.as_deref(),
            &labels,
            None,
        )
    })
    .await;
    let tiles = match res {
        Ok(Ok(t)) => t,
        Ok(Err(e)) => return failed(e),
        Err(e) => return failed(e),
    };
    let events: Vec<serde_json::Value> = tiles
        .into_iter()
        .map(|t| {
            json!({
                "from": t.ev.start.format("%Y-%m-%dT%H:%M:%S").to_string(),
                "to": t.ev.end.format("%Y-%m-%dT%H:%M:%S").to_string(),
                "place": t.ev.place,
                "items": t.ev.ids.len(),
                "cover": thumb_path(t.ev.cover, &t.hash),
                "people": t.people,
            })
        })
        .collect();
    ok(json!({ "events": events }))
}

/// GET /api/v1/countries: countries by the nearest town of each picture
/// with a position, most pictures first.
async fn countries(State(st): State<AppState>, Extension(viewer): Extension<Viewer>) -> Response {
    let Some(places) = st.places.clone() else {
        return ok(json!({ "countries": [] }));
    };
    match web::countries_data(&st, &viewer, places).await {
        Ok(cs) => {
            let v: Vec<serde_json::Value> = cs
                .into_iter()
                .map(|c| {
                    json!({
                        "code": c.code,
                        "name": c.name,
                        "items": c.items,
                        "days": c.days.len(),
                        "cover": (c.cover.1 != 0).then(|| thumb_path(c.cover.1, &c.cover.2)),
                    })
                })
                .collect();
            ok(json!({ "countries": v }))
        }
        Err(e) => failed(e),
    }
}

/// Items one request changes at most.
const MANY: usize = 2000;

/// A JSON body of at most 64 KiB, or a 400.
fn body_json<T: serde::de::DeserializeOwned>(body: &[u8]) -> Result<T, Box<Response>> {
    if body.len() > 64 * 1024 {
        return Err(Box::new(error(
            StatusCode::PAYLOAD_TOO_LARGE,
            "body too large",
        )));
    }
    serde_json::from_slice(body)
        .map_err(|e| Box::new(error(StatusCode::BAD_REQUEST, &format!("body: {e}"))))
}

/// Set a per-person mark on the listed items the viewer may see; the
/// others are left alone. Answers how many changed.
async fn mark_many(
    st: &AppState,
    viewer: &Viewer,
    mut ids: Vec<u64>,
    set: impl Fn(&index::Index, &str, u64) -> anyhow::Result<()> + Send + 'static,
) -> Response {
    ids.truncate(MANY);
    let idx = st.index.clone();
    let me = person(viewer);
    let v = viewer.clone();
    let res = tokio::task::spawn_blocking(move || -> anyhow::Result<usize> {
        let mut n = 0;
        for id in ids {
            if idx.locate(id)?.is_some_and(|r| v.may_see(&r.label)) {
                set(&idx, &me, id)?;
                n += 1;
            }
        }
        Ok(n)
    })
    .await;
    match res {
        Ok(Ok(n)) => ok(json!({ "changed": n })),
        Ok(Err(e)) => failed(e),
        Err(e) => failed(e),
    }
}

#[derive(Deserialize)]
struct FavMany {
    ids: Vec<u64>,
    fav: bool,
}

/// POST /api/v1/items/fav `{"ids": [...], "fav": true}`.
async fn fav_many(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    body: axum::body::Bytes,
) -> Response {
    let b: FavMany = match body_json(&body) {
        Ok(b) => b,
        Err(r) => return *r,
    };
    let on = b.fav;
    mark_many(&st, &viewer, b.ids, move |idx, me, id| {
        idx.set_fav(me, id, on)
    })
    .await
}

#[derive(Deserialize)]
struct HideMany {
    ids: Vec<u64>,
    hidden: bool,
}

/// POST /api/v1/items/hidden `{"ids": [...], "hidden": true}`: hide (or
/// show again) for this person only (REQ-DUP-002).
async fn hide_many(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    body: axum::body::Bytes,
) -> Response {
    let b: HideMany = match body_json(&body) {
        Ok(b) => b,
        Err(r) => return *r,
    };
    let on = b.hidden;
    mark_many(&st, &viewer, b.ids, move |idx, me, id| {
        idx.set_hidden(me, id, on)
    })
    .await
}

async fn hide_one(st: AppState, viewer: Viewer, id: u64, on: bool) -> Response {
    let idx = st.index.clone();
    let me = person(&viewer);
    let res = tokio::task::spawn_blocking(move || -> anyhow::Result<bool> {
        if !idx.locate(id)?.is_some_and(|r| viewer.may_see(&r.label)) {
            return Ok(false);
        }
        idx.set_hidden(&me, id, on)?;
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

/// PUT /api/v1/items/{id}/hidden
async fn hide_on(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    UrlPath(id): UrlPath<u64>,
) -> Response {
    hide_one(st, viewer, id, true).await
}

/// DELETE /api/v1/items/{id}/hidden
async fn hide_off(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    UrlPath(id): UrlPath<u64>,
) -> Response {
    hide_one(st, viewer, id, false).await
}

/// GET /api/v1/hidden: what this person hid, newest first.
async fn hidden(State(st): State<AppState>, Extension(viewer): Extension<Viewer>) -> Response {
    let idx = st.index.clone();
    let me = person(&viewer);
    let labels = viewer.labels.clone();
    let res = tokio::task::spawn_blocking(move || -> anyhow::Result<Vec<index::Item>> {
        let favs = idx.favs(&me)?;
        let mut out = Vec::new();
        for id in idx.hidden(&me)? {
            if let Some(r) = idx.locate(id)?.filter(|r| labels.contains(&r.label)) {
                out.push(record_item(id, &r, &favs));
            }
        }
        out.sort_by(|a, b| (&b.taken_local, b.id).cmp(&(&a.taken_local, a.id)));
        Ok(out)
    })
    .await;
    match res {
        Ok(Ok(items)) => items_answer(&st, items).await,
        Ok(Err(e)) => failed(e),
        Err(e) => failed(e),
    }
}

#[derive(Deserialize)]
struct NewAlbum {
    name: String,
    #[serde(default)]
    ids: Vec<u64>,
}

/// Put the listed items the viewer may see into `album`; how many.
fn add_to_album(
    idx: &index::Index,
    viewer: &Viewer,
    album: u64,
    ids: &[u64],
) -> anyhow::Result<usize> {
    let mut n = 0;
    for &id in ids.iter().take(MANY) {
        if idx.locate(id)?.is_some_and(|r| viewer.may_see(&r.label)) {
            idx.set_in_album(album, id, true)?;
            n += 1;
        }
    }
    Ok(n)
}

/// POST /api/v1/albums `{"name": "...", "ids": [...]}`: a new album of
/// this person's, optionally with items. Answers `{"id": ...}`.
async fn album_new(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    body: axum::body::Bytes,
) -> Response {
    let b: NewAlbum = match body_json(&body) {
        Ok(b) => b,
        Err(r) => return *r,
    };
    let Some(name) = web::album_name(&b.name) else {
        return error(StatusCode::BAD_REQUEST, "an album needs a name");
    };
    let idx = st.index.clone();
    let me = person(&viewer);
    let res = tokio::task::spawn_blocking(move || -> anyhow::Result<u64> {
        let id = idx.create_album(&me, &name, web::now_secs())?;
        add_to_album(&idx, &viewer, id, &b.ids)?;
        Ok(id)
    })
    .await;
    match res {
        Ok(Ok(id)) => (StatusCode::CREATED, ok(json!({ "id": id }))).into_response(),
        Ok(Err(e)) => failed(e),
        Err(e) => failed(e),
    }
}

#[derive(Deserialize)]
struct AlbumChange {
    name: Option<String>,
    shared: Option<bool>,
}

/// Run `f` on the viewer's own album; 404 when it is not theirs.
async fn own_album_do<T: Send + 'static>(
    st: &AppState,
    viewer: &Viewer,
    album: u64,
    f: impl FnOnce(&index::Index) -> anyhow::Result<T> + Send + 'static,
) -> Result<T, Response> {
    let idx = st.index.clone();
    let me = person(viewer);
    let res = tokio::task::spawn_blocking(move || -> anyhow::Result<Option<T>> {
        if web::own_album(&idx, album, &me)?.is_none() {
            return Ok(None);
        }
        f(&idx).map(Some)
    })
    .await;
    match res {
        Ok(Ok(Some(v))) => Ok(v),
        Ok(Ok(None)) => Err(error(StatusCode::NOT_FOUND, "no such album of yours")),
        Ok(Err(e)) => Err(failed(e)),
        Err(e) => Err(failed(e)),
    }
}

/// PATCH /api/v1/albums/{id} `{"name": "...", "shared": true}`: rename,
/// share with the household or stop sharing. Only the owner.
async fn album_change(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    UrlPath(album): UrlPath<u64>,
    body: axum::body::Bytes,
) -> Response {
    let b: AlbumChange = match body_json(&body) {
        Ok(b) => b,
        Err(r) => return *r,
    };
    let name = match b.name.as_deref().map(web::album_name) {
        Some(None) => return error(StatusCode::BAD_REQUEST, "an album needs a name"),
        Some(Some(n)) => Some(n),
        None => None,
    };
    let shared = b.shared;
    match own_album_do(&st, &viewer, album, move |idx| {
        if let Some(n) = name {
            idx.rename_album(album, &n)?;
        }
        if let Some(on) = shared {
            idx.share_album(album, on)?;
        }
        Ok(())
    })
    .await
    {
        Ok(()) => StatusCode::NO_CONTENT.into_response(),
        Err(r) => r,
    }
}

/// DELETE /api/v1/albums/{id}: the album goes; its pictures stay.
async fn album_delete(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    UrlPath(album): UrlPath<u64>,
) -> Response {
    match own_album_do(&st, &viewer, album, move |idx| idx.delete_album(album)).await {
        Ok(()) => StatusCode::NO_CONTENT.into_response(),
        Err(r) => r,
    }
}

#[derive(Deserialize)]
struct Ids {
    ids: Vec<u64>,
}

/// POST /api/v1/albums/{id}/items `{"ids": [...]}`: add items.
async fn album_add(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    UrlPath(album): UrlPath<u64>,
    body: axum::body::Bytes,
) -> Response {
    let b: Ids = match body_json(&body) {
        Ok(b) => b,
        Err(r) => return *r,
    };
    let v = viewer.clone();
    match own_album_do(&st, &viewer, album, move |idx| {
        add_to_album(idx, &v, album, &b.ids)
    })
    .await
    {
        Ok(n) => ok(json!({ "changed": n })),
        Err(r) => r,
    }
}

/// POST /api/v1/albums/{id}/remove `{"ids": [...]}`: take items out.
async fn album_remove(
    State(st): State<AppState>,
    Extension(viewer): Extension<Viewer>,
    UrlPath(album): UrlPath<u64>,
    body: axum::body::Bytes,
) -> Response {
    let b: Ids = match body_json(&body) {
        Ok(b) => b,
        Err(r) => return *r,
    };
    match own_album_do(&st, &viewer, album, move |idx| {
        let held = idx.album_items(album)?;
        let mut n = 0;
        for id in b.ids.into_iter().take(MANY).filter(|i| held.contains(i)) {
            idx.set_in_album(album, id, false)?;
            n += 1;
        }
        Ok(n)
    })
    .await
    {
        Ok(n) => ok(json!({ "changed": n })),
        Err(r) => r,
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
