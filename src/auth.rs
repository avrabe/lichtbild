//! Login through the house OIDC provider (REQ-AUTH-001) and per-person
//! scoping (REQ-AUTH-002, DD-013).
//!
//! Authorization code flow with PKCE against one issuer. The issuer is the
//! only host lichtbild contacts (SSC-003); its certificate may come from a
//! private CA given as a PEM bundle. Sessions live in memory: a restart
//! costs one more round trip to the provider.

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::Mutex;
use std::time::{Duration, Instant};

use anyhow::{bail, Context, Result};
use openidconnect::core::{CoreAuthenticationFlow, CoreClient, CoreProviderMetadata};
use openidconnect::{
    AuthorizationCode, ClientId, ClientSecret, CsrfToken, IssuerUrl, Nonce, OAuth2TokenResponse,
    PkceCodeChallenge, PkceCodeVerifier, RedirectUrl, Scope, TokenResponse,
};
use serde::Deserialize;

type Client = CoreClient<
    openidconnect::EndpointSet,
    openidconnect::EndpointNotSet,
    openidconnect::EndpointNotSet,
    openidconnect::EndpointNotSet,
    openidconnect::EndpointMaybeSet,
    openidconnect::EndpointMaybeSet,
>;

/// One person: which library is theirs, how the provider names them, and
/// which other libraries they may see (owner decision: own only unless
/// granted here).
#[derive(Debug, Clone, Default, Deserialize, PartialEq, Eq)]
#[serde(deny_unknown_fields)]
pub struct Person {
    pub label: String,
    pub oidc_subject: Option<String>,
    pub oidc_email: Option<String>,
    #[serde(default)]
    pub sees: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct OidcSettings {
    pub issuer: String,
    pub client_id: String,
    pub client_secret_file: PathBuf,
    pub ca_file: Option<PathBuf>,
    /// Audiences besides the client id an ID token may carry, e.g. the
    /// provider's project id (Zitadel always adds it). Accepted only when
    /// `azp` names this client.
    pub trusted_audiences: Vec<String>,
    /// External base URL, e.g. https://host/lichtbild (no trailing slash).
    pub public_url: String,
    /// The phone apps' login (REQ-AUTH-004); None: the apps cannot sign in.
    pub app: Option<AppLogin>,
}

/// The phone apps sign in at the provider as a native app (PKCE, no
/// secret) and hand the code to the server, which exchanges it.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AppLogin {
    pub client_id: String,
    pub redirect_uri: String,
}

/// Where the provider sends the app back to, unless configured otherwise.
pub const APP_REDIRECT: &str = "eu.pulseengine.lichtbild:/auth";

/// Which client a code was issued to.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Which {
    Web,
    App,
}

/// Who is looking: the libraries they may see. Without login configured
/// (operator mode, loopback only) every library is visible.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Viewer {
    pub labels: Vec<String>,
    pub name: Option<String>,
}

impl Viewer {
    pub fn may_see(&self, label: &str) -> bool {
        self.labels.iter().any(|l| l == label)
    }
}

#[derive(Debug, Clone)]
struct Session {
    viewer: Viewer,
    expires: Instant,
    /// Started by a phone app (REQ-AUTH-004): its token is accepted only
    /// as a Bearer token, a web session only as the cookie.
    app: bool,
}

/// Prefix of a stored identity for an app's session.
const APP_MARK: &str = "app|";

/// Where sessions outlive a restart (the index, so an upgrade does not sign
/// the household out). Keys are the SHA-256 of the session id, never the
/// id itself; the value names the person, whose access is worked out again
/// from the current configuration.
pub trait SessionStore: Send + Sync {
    /// `identity` is how the person signed in ("sub:<subject>" or
    /// "email:<address>"); a restored session must still match it.
    fn put_session(&self, key: &str, person: &str, identity: &str, expires_unix: u64)
        -> Result<()>;
    fn get_session(&self, key: &str) -> Result<Option<(String, String, u64)>>;
    fn remove_session(&self, key: &str) -> Result<()>;
}

/// The store key for a session id.
pub fn session_key(sid: &str) -> String {
    use sha2::Digest;
    format!("{:x}", sha2::Sha256::digest(sid.as_bytes()))
}

fn unix_now() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map_or(0, |d| d.as_secs())
}

struct Pending {
    verifier: PkceCodeVerifier,
    nonce: Nonce,
    next: String,
    created: Instant,
    /// Random value also set as a cookie in the browser that started the
    /// login; the callback must carry it (login CSRF).
    binding: String,
}

const SESSION_TTL: Duration = Duration::from_secs(30 * 24 * 3600);
const PENDING_TTL: Duration = Duration::from_secs(10 * 60);
/// Pending logins kept at most; the oldest go first (unauthenticated input).
pub const PENDING_MAX: usize = 1000;
/// Longest `next` kept; longer ones are dropped.
pub const NEXT_MAX: usize = 512;
/// After a failed discovery, fail fast for this long.
const DISCOVERY_BACKOFF: Duration = Duration::from_secs(30);
pub const COOKIE: &str = "lichtbild_session";
/// The login-binding cookie, set by /auth/login, read by /auth/callback.
pub const LOGIN_COOKIE: &str = "lichtbild_login";

pub struct Auth {
    settings: OidcSettings,
    secret: String,
    http: openidconnect::reqwest::Client,
    metadata: tokio::sync::Mutex<Option<CoreProviderMetadata>>,
    discovery_failed: Mutex<Option<Instant>>,
    pending: Mutex<HashMap<String, Pending>>,
    sessions: Mutex<HashMap<String, Session>>,
    store: Option<std::sync::Arc<dyn SessionStore>>,
    people: Vec<Person>,
    roots: Vec<String>,
}

/// A `next` target after login: a path inside the app, never another site
/// and never out of the base path.
pub fn safe_next(next: &str) -> String {
    let n = next.trim_start_matches('/');
    let path = n.split(['?', '#']).next().unwrap_or("");
    let ok = n.len() <= NEXT_MAX
        && !n.contains("://")
        && !n.starts_with('/')
        && !n.contains('\\')
        && !n.contains('%')
        && !path.split('/').any(|seg| seg == "." || seg == "..")
        && n.chars().all(|c| !c.is_control());
    if ok {
        n.to_string()
    } else {
        String::new()
    }
}

impl Auth {
    pub fn new(settings: OidcSettings, people: Vec<Person>, roots: Vec<String>) -> Result<Auth> {
        let secret = std::fs::read_to_string(&settings.client_secret_file)
            .with_context(|| "LICHTBILD_OIDC_CLIENT_SECRET_FILE".to_string())?
            .trim()
            .to_string();
        if secret.is_empty() {
            bail!("the OIDC client secret file is empty");
        }
        let mut builder = openidconnect::reqwest::ClientBuilder::new()
            // OIDC endpoints must not redirect (and a redirect could leave
            // the issuer host).
            .redirect(openidconnect::reqwest::redirect::Policy::none())
            .timeout(Duration::from_secs(15));
        if let Some(ca) = &settings.ca_file {
            let pem = std::fs::read(ca).with_context(|| "LICHTBILD_OIDC_CA_FILE".to_string())?;
            for cert in openidconnect::reqwest::Certificate::from_pem_bundle(&pem)
                .context("LICHTBILD_OIDC_CA_FILE: not a PEM bundle")?
            {
                builder = builder.add_root_certificate(cert);
            }
        }
        let http = builder.build().context("HTTP client for the OIDC issuer")?;
        for p in &people {
            if !roots.contains(&p.label) {
                bail!("[[people]] label {:?} is not a configured root", p.label);
            }
            if p.oidc_subject.is_none() && p.oidc_email.is_none() {
                bail!("[[people]] {:?}: set oidc_subject or oidc_email", p.label);
            }
            for s in &p.sees {
                if !roots.contains(s) {
                    bail!(
                        "[[people]] {:?}: sees {:?}, which is not a configured root",
                        p.label,
                        s
                    );
                }
            }
        }
        IssuerUrl::new(settings.issuer.clone()).context("LICHTBILD_OIDC_ISSUER")?;
        RedirectUrl::new(format!("{}/auth/callback", settings.public_url))
            .context("LICHTBILD_PUBLIC_URL")?;
        Ok(Auth {
            settings,
            secret,
            http,
            metadata: tokio::sync::Mutex::new(None),
            discovery_failed: Mutex::new(None),
            pending: Mutex::new(HashMap::new()),
            sessions: Mutex::new(HashMap::new()),
            store: None,
            people,
            roots,
        })
    }

    /// Cookies are Secure when the public URL is https.
    pub fn secure_cookies(&self) -> bool {
        self.settings.public_url.starts_with("https://")
    }

    async fn metadata(&self, refresh: bool) -> Result<CoreProviderMetadata> {
        let mut m = self.metadata.lock().await;
        if refresh || m.is_none() {
            let failed = *self.discovery_failed.lock().expect("lock");
            if failed.is_some_and(|t| t.elapsed() < DISCOVERY_BACKOFF) && !refresh {
                bail!("OIDC discovery failed recently; not retrying yet");
            }
            let found = CoreProviderMetadata::discover_async(
                IssuerUrl::new(self.settings.issuer.clone())?,
                &self.http,
            )
            .await
            .context("OIDC discovery")
            .and_then(|md| self.check_endpoints(&md).map(|()| md));
            match found {
                Ok(md) => {
                    *self.discovery_failed.lock().expect("lock") = None;
                    *m = Some(md);
                }
                Err(e) => {
                    *self.discovery_failed.lock().expect("lock") = Some(Instant::now());
                    return Err(e);
                }
            }
        }
        Ok(m.clone().expect("set above"))
    }

    /// The endpoints lichtbild itself calls (token, keys) must be on the
    /// issuer's host: the issuer is the only outbound destination (SSC-003).
    fn check_endpoints(&self, md: &CoreProviderMetadata) -> Result<()> {
        let origin = |u: &openidconnect::url::Url| {
            (
                u.scheme().to_string(),
                u.host_str().map(str::to_string),
                u.port_or_known_default(),
            )
        };
        let issuer = openidconnect::url::Url::parse(&self.settings.issuer)?;
        let want = origin(&issuer);
        let mut urls = vec![md.jwks_uri().url().clone()];
        if let Some(t) = md.token_endpoint() {
            urls.push(t.url().clone());
        }
        for u in urls {
            if origin(&u) != want {
                bail!("OIDC endpoint {} is not on the issuer's host", u);
            }
        }
        Ok(())
    }

    fn client(&self, md: CoreProviderMetadata) -> Result<Client> {
        self.client_of(md, Which::Web)
    }

    fn client_of(&self, md: CoreProviderMetadata, which: Which) -> Result<Client> {
        let (id, secret, redirect) = match which {
            Which::Web => (
                self.settings.client_id.clone(),
                Some(ClientSecret::new(self.secret.clone())),
                format!("{}/auth/callback", self.settings.public_url),
            ),
            Which::App => {
                let a = self
                    .settings
                    .app
                    .as_ref()
                    .context("no app login configured")?;
                (a.client_id.clone(), None, a.redirect_uri.clone())
            }
        };
        Ok(
            CoreClient::from_provider_metadata(md, ClientId::new(id), secret)
                .set_redirect_uri(RedirectUrl::new(redirect)?),
        )
    }

    /// Start a login: the provider URL to redirect the browser to, and the
    /// binding value to set as the LOGIN_COOKIE in this browser.
    pub async fn login_url(&self, next: &str) -> Result<(String, String)> {
        let client = self.client(self.metadata(false).await?)?;
        let (challenge, verifier) = PkceCodeChallenge::new_random_sha256();
        let (url, state, nonce) = client
            .authorize_url(
                CoreAuthenticationFlow::AuthorizationCode,
                CsrfToken::new_random,
                Nonce::new_random,
            )
            .add_scope(Scope::new("email".into()))
            .add_scope(Scope::new("profile".into()))
            .set_pkce_challenge(challenge)
            .url();
        let binding = CsrfToken::new_random_len(32).secret().clone();
        let mut p = self.pending.lock().expect("pending lock");
        p.retain(|_, v| v.created.elapsed() < PENDING_TTL);
        while p.len() >= PENDING_MAX {
            let oldest = p
                .iter()
                .min_by_key(|(_, v)| v.created)
                .map(|(k, _)| k.clone());
            match oldest {
                Some(k) => p.remove(&k),
                None => break,
            };
        }
        p.insert(
            state.secret().clone(),
            Pending {
                verifier,
                nonce,
                next: safe_next(next),
                created: Instant::now(),
                binding: binding.clone(),
            },
        );
        Ok((url.to_string(), binding))
    }

    /// Pending logins held now (tests of the cap).
    #[doc(hidden)]
    pub fn pending_len(&self) -> usize {
        self.pending.lock().expect("pending lock").len()
    }

    /// Finish a login: exchange the code, verify the ID token, map the
    /// identity to a person. Returns the session id and where to go next.
    pub async fn callback(
        &self,
        code: &str,
        state: &str,
        binding: Option<&str>,
    ) -> Result<(String, String), LoginError> {
        let pending = {
            let mut p = self.pending.lock().expect("pending lock");
            // The browser must be the one that started this login; check
            // before consuming, so a foreign callback cannot burn it.
            let bound = p.get(state).is_some_and(|v| {
                binding.is_some_and(|b| constant_time_eq(b.as_bytes(), v.binding.as_bytes()))
            });
            if !bound {
                return Err(LoginError::UnknownState);
            }
            p.remove(state)
                .filter(|v| v.created.elapsed() < PENDING_TTL)
                .ok_or(LoginError::UnknownState)?
        };
        let (sid, _) = self
            .exchange(Which::Web, code, pending.verifier, &pending.nonce)
            .await?;
        Ok((sid, pending.next))
    }

    /// The app login's settings, for GET /api/v1/info.
    /// This server's public URL in the form the app compares and hashes.
    pub fn public_url(&self) -> String {
        canonical_url(&self.settings.public_url)
    }

    pub fn app_login(&self) -> Option<(&str, &AppLogin)> {
        self.settings
            .app
            .as_ref()
            .map(|a| (self.settings.issuer.as_str(), a))
    }

    /// Finish a phone app's login (REQ-AUTH-004): the app ran the
    /// authorization request itself (PKCE) and hands over the code, its
    /// verifier and the salt of its nonce. The nonce is [`app_nonce`] of
    /// this server's public URL, so a code obtained by an app that was
    /// talking to another address (a spoofed announcement relaying the
    /// login) fails the ID token's nonce check here. Returns the API
    /// token, the person's name and when the token expires (Unix seconds).
    pub async fn app_session(
        &self,
        code: &str,
        verifier: &str,
        salt: &str,
    ) -> Result<(String, String, u64), LoginError> {
        if self.settings.app.is_none() {
            return Err(LoginError::Provider(anyhow::anyhow!(
                "no app login configured"
            )));
        }
        // RFC 7636 4.1: 43 to 128 unreserved characters.
        let unreserved = |c: char| c.is_ascii_alphanumeric() || matches!(c, '-' | '.' | '_' | '~');
        if !(43..=128).contains(&verifier.len()) || !verifier.chars().all(unreserved) {
            return Err(LoginError::BadRequest("code_verifier"));
        }
        if code.is_empty() || code.len() > 2048 || code.chars().any(|c| c.is_control()) {
            return Err(LoginError::BadRequest("code"));
        }
        if !(22..=128).contains(&salt.len()) || !salt.chars().all(unreserved) {
            return Err(LoginError::BadRequest("nonce_salt"));
        }
        let nonce = app_nonce(&self.settings.public_url, salt);
        let (sid, viewer) = self
            .exchange(
                Which::App,
                code,
                PkceCodeVerifier::new(verifier.to_string()),
                &Nonce::new(nonce),
            )
            .await?;
        Ok((
            sid,
            viewer.name.unwrap_or_default(),
            unix_now() + SESSION_TTL.as_secs(),
        ))
    }

    /// Exchange a code issued to `which`, verify the ID token, map the
    /// identity to a person and start a session for them.
    async fn exchange(
        &self,
        which: Which,
        code: &str,
        verifier: PkceCodeVerifier,
        nonce: &Nonce,
    ) -> Result<(String, Viewer), LoginError> {
        let client_id = match which {
            Which::Web => self.settings.client_id.clone(),
            Which::App => self
                .settings
                .app
                .as_ref()
                .map(|a| a.client_id.clone())
                .unwrap_or_default(),
        };
        let md = self.metadata(false).await.map_err(LoginError::Provider)?;
        let client = self.client_of(md, which).map_err(LoginError::Provider)?;
        let token = client
            .exchange_code(AuthorizationCode::new(code.to_string()))
            .map_err(|e| LoginError::Provider(e.into()))?
            .set_pkce_verifier(verifier)
            .request_async(&self.http)
            .await
            .map_err(|e| match which {
                // A code the provider refuses is the app's fault, not ours.
                Which::App => LoginError::InvalidToken(format!("token exchange: {e}")),
                Which::Web => LoginError::Provider(anyhow::anyhow!("token exchange: {e}")),
            })?;
        let _ = token.access_token();
        let id_token = token
            .id_token()
            .ok_or_else(|| LoginError::Provider(anyhow::anyhow!("no ID token")))?;
        // Verify signature, issuer, audience, expiry and nonce. On a failure,
        // fetch the keys once more in case the provider rotated them.
        let trusted = self.settings.trusted_audiences.clone();
        let verifier = client
            .id_token_verifier()
            .set_other_audience_verifier_fn(move |a| trusted.iter().any(|t| t == a.as_str()));
        let first = id_token.claims(&verifier, nonce).cloned();
        let claims = match first {
            Ok(c) => c,
            Err(_) => {
                let md = self.metadata(true).await.map_err(LoginError::Provider)?;
                let fresh = self.client_of(md, which).map_err(LoginError::Provider)?;
                let trusted = self.settings.trusted_audiences.clone();
                let verifier = fresh
                    .id_token_verifier()
                    .set_other_audience_verifier_fn(move |a| {
                        trusted.iter().any(|t| t == a.as_str())
                    });
                id_token
                    .claims(&verifier, nonce)
                    .map_err(|e| LoginError::InvalidToken(e.to_string()))?
                    .clone()
            }
        };
        check_authorized_party(
            claims.audiences().len(),
            claims.authorized_party().map(|a| a.as_str()),
            &client_id,
        )
        .map_err(LoginError::InvalidToken)?;
        let subject = claims.subject().as_str().to_string();
        let email = claims
            .email()
            .filter(|_| claims.email_verified().unwrap_or(false))
            .map(|e| e.as_str().to_ascii_lowercase());
        let viewer = self
            .viewer_for(&subject, email.as_deref())
            .ok_or(LoginError::NotAPerson)?;
        let sid = CsrfToken::new_random_len(32).secret().clone();
        if let (Some(store), Some(person)) = (&self.store, viewer.name.as_deref()) {
            // The identity the person was found by, as viewer_for does.
            let by_subject = self
                .people
                .iter()
                .any(|p| p.label == person && p.oidc_subject.as_deref() == Some(subject.as_str()));
            let identity = if by_subject {
                format!("sub:{subject}")
            } else {
                format!("email:{}", email.as_deref().unwrap_or_default())
            };
            let identity = match which {
                Which::App => format!("{APP_MARK}{identity}"),
                Which::Web => identity,
            };
            // A session that cannot be stored still works until a restart.
            if let Err(e) = store.put_session(
                &session_key(&sid),
                person,
                &identity,
                unix_now() + SESSION_TTL.as_secs(),
            ) {
                tracing::error!("login: session not stored: {e:#}");
            }
        }
        let mut s = self.sessions.lock().expect("sessions lock");
        s.retain(|_, v| v.expires > Instant::now());
        s.insert(
            sid.clone(),
            Session {
                viewer: viewer.clone(),
                expires: Instant::now() + SESSION_TTL,
                app: which == Which::App,
            },
        );
        Ok((sid, viewer))
    }

    /// The person this identity is: by subject; by verified email only for
    /// people configured without a subject, so an email claim cannot stand
    /// in for a person bound to a subject.
    pub fn viewer_for(&self, subject: &str, email: Option<&str>) -> Option<Viewer> {
        let p = self
            .people
            .iter()
            .find(|p| p.oidc_subject.as_deref() == Some(subject))
            .or_else(|| {
                let email = email?;
                self.people.iter().find(|p| {
                    p.oidc_subject.is_none()
                        && p.oidc_email
                            .as_deref()
                            .is_some_and(|e| e.eq_ignore_ascii_case(email))
                })
            })?;
        Some(self.viewer_of(p))
    }

    fn viewer_of(&self, p: &Person) -> Viewer {
        let mut labels = vec![p.label.clone()];
        for s in &p.sees {
            if !labels.contains(s) && self.roots.contains(s) {
                labels.push(s.clone());
            }
        }
        Viewer {
            labels,
            name: Some(p.label.clone()),
        }
    }

    /// Keep sessions in `store` as well, so they outlive a restart.
    pub fn with_store(mut self, store: std::sync::Arc<dyn SessionStore>) -> Self {
        self.store = Some(store);
        self
    }

    /// The viewer of a web session (the browser's cookie).
    pub fn session(&self, sid: &str) -> Option<Viewer> {
        self.lookup(sid, false)
    }

    /// The viewer of a phone app's token (a Bearer header).
    pub fn app_token(&self, token: &str) -> Option<Viewer> {
        self.lookup(token, true)
    }

    fn lookup(&self, sid: &str, app: bool) -> Option<Viewer> {
        // One lock across the memory check, the store read and the insert,
        // so a concurrent sign-out cannot be undone by a restore.
        let mut s = self.sessions.lock().expect("sessions lock");
        if let Some(v) = s.get(sid).filter(|v| v.expires > Instant::now()) {
            // A web session is no app token, and the other way round.
            return (v.app == app).then(|| v.viewer.clone());
        }
        // Not in memory (the server restarted): the stored session, for a
        // person who is still configured with the identity they signed in
        // with, with today's grants.
        let store = self.store.as_ref()?;
        let (person, identity, expires) = store.get_session(&session_key(sid)).ok()??;
        let now = unix_now();
        if expires <= now {
            return None;
        }
        let (stored_app, identity) = match identity.strip_prefix(APP_MARK) {
            Some(rest) => (true, rest.to_string()),
            None => (false, identity),
        };
        if stored_app != app {
            return None;
        }
        let p = self.people.iter().find(|p| p.label == person)?;
        let still = match identity.split_once(':') {
            Some(("sub", sub)) => p.oidc_subject.as_deref() == Some(sub),
            Some(("email", mail)) => {
                p.oidc_subject.is_none()
                    && p.oidc_email
                        .as_deref()
                        .is_some_and(|e| !mail.is_empty() && e.eq_ignore_ascii_case(mail))
            }
            _ => false,
        };
        if !still {
            return None;
        }
        let viewer = self.viewer_of(p);
        s.insert(
            sid.to_string(),
            Session {
                viewer: viewer.clone(),
                expires: Instant::now() + Duration::from_secs(expires - now),
                app,
            },
        );
        Some(viewer)
    }

    /// End a session: the stored one first, then memory, under the lock
    /// session() restores under. Err when the stored session could not be
    /// removed (it would come back after a restart).
    pub fn logout(&self, sid: &str) -> Result<()> {
        let mut s = self.sessions.lock().expect("sessions lock");
        if let Some(store) = &self.store {
            store.remove_session(&session_key(sid))?;
        }
        s.remove(sid);
        Ok(())
    }
}

/// OIDC Core 3.1.3.7 steps 4-5, which openidconnect leaves to the client:
/// a token with several audiences must name this client as `azp`, and an
/// `azp`, when present, must be this client.
fn check_authorized_party(
    audiences: usize,
    azp: Option<&str>,
    client_id: &str,
) -> Result<(), String> {
    match azp {
        Some(a) if a != client_id => Err(format!("authorized party {a:?} is not this client")),
        None if audiences > 1 => Err("several audiences but no authorized party".into()),
        _ => Ok(()),
    }
}

fn constant_time_eq(a: &[u8], b: &[u8]) -> bool {
    a.len() == b.len() && a.iter().zip(b).fold(0u8, |acc, (x, y)| acc | (x ^ y)) == 0
}

#[derive(Debug)]
pub enum LoginError {
    /// A malformed request from the app (the field named).
    BadRequest(&'static str),
    /// The state is unknown or expired (a replayed or stale callback).
    UnknownState,
    /// The provider could not be reached or answered wrongly.
    Provider(anyhow::Error),
    /// The ID token failed verification.
    InvalidToken(String),
    /// A valid identity that is not one of the configured people.
    NotAPerson,
}

/// A URL as the app normalises it: scheme and host in lower case, no
/// default port, no trailing slash.
pub fn canonical_url(url: &str) -> String {
    let url = url.trim().trim_end_matches('/');
    let Some((scheme, rest)) = url.split_once("://") else {
        return url.to_string();
    };
    let scheme = scheme.to_ascii_lowercase();
    let (authority, path) = match rest.find('/') {
        Some(i) => rest.split_at(i),
        None => (rest, ""),
    };
    let mut authority = authority.to_ascii_lowercase();
    let default = if scheme == "https" { ":443" } else { ":80" };
    if authority.ends_with(default) {
        authority.truncate(authority.len() - default.len());
    }
    format!("{scheme}://{authority}{path}")
}

/// The nonce a phone app sends to the provider when signing in to the
/// server at `public_url`: lower-case hex of SHA-256("lichtbild-app" LF
/// url LF salt). The app computes it from the address it talks to; the server
/// from its own, so the two only agree for the same server.
pub fn app_nonce(public_url: &str, salt: &str) -> String {
    use sha2::Digest as _;
    let mut h = sha2::Sha256::new();
    h.update(b"lichtbild-app\n");
    h.update(canonical_url(public_url).as_bytes());
    h.update(b"\n");
    h.update(salt.as_bytes());
    h.finalize().iter().map(|b| format!("{b:02x}")).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    // The Android app's ApiTest pins the same vector.
    #[test]
    fn the_app_nonce_binds_the_server_address() {
        let v = "4dceafdd1b79909b82e043a9a8757e8f225894b299fd144541923665af6da27f";
        let salt = "salt-of-the-app-0123456789";
        assert_eq!(app_nonce("https://photos.example/lichtbild", salt), v);
        assert_eq!(app_nonce("HTTPS://Photos.Example:443/lichtbild/", salt), v);
        assert_ne!(app_nonce("https://photos.example/other", salt), v);
        assert_ne!(
            app_nonce("https://photos.example/lichtbild", "another-salt"),
            v
        );
    }

    #[test]
    fn next_stays_inside_the_app() {
        assert_eq!(safe_next("t/p1?from=2023-05"), "t/p1?from=2023-05");
        assert_eq!(safe_next("/t/p1"), "t/p1");
        assert_eq!(safe_next("https://evil.example/"), "");
        // Leading slashes go: what is left is a path inside the app.
        assert_eq!(safe_next("//evil.example/"), "evil.example/");
        assert_eq!(safe_next("/\\evil.example"), "");
        assert_eq!(safe_next("t/../../x"), "");
        assert_eq!(safe_next("t/p1\r\nSet-Cookie: x"), "");
        assert_eq!(safe_next("%2e%2e/other-app/"), "");
        assert_eq!(safe_next("t/./p1"), "");
        assert_eq!(safe_next(&"a".repeat(NEXT_MAX + 1)), "");
        assert_eq!(safe_next("v/p1/3?x=a.b"), "v/p1/3?x=a.b");
    }
}
