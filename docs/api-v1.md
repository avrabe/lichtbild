# lichtbild API v1

The JSON API the phone apps use (REQ-API-001). It shows exactly what the web
pages show the same person: the same libraries, the same hidden and duplicate
rules. Everything is under `{server}/api/v1`, where `{server}` is the
external base URL (`LICHTBILD_PUBLIC_URL`, e.g. `https://photos.example/lichtbild`).

Answers are JSON (UTF-8). A failure answers with an HTTP status and
`{"error": "<text>"}`. Unknown fields must be ignored by clients; fields are
only added within v1, never renamed or removed.

## Signing in (REQ-AUTH-004)

Every route except `GET /info` and `POST /session` needs
`Authorization: Bearer <token>`. Without a valid token the answer is `401`.
Cookies are not accepted under `/api/`.

The app signs in with the house's OIDC provider as a native app
(authorization code with PKCE S256, system browser), then hands the code to
the server, which exchanges it, verifies the ID token and returns a token for
this API:

1. `GET /info` gives the provider and the app's client id.
2. The app opens `login.issuer`'s authorization endpoint (from the issuer's
   `/.well-known/openid-configuration`) with `client_id`, `redirect_uri`,
   `scope`, `code_challenge` (S256), `state` and `nonce`, where `nonce` is
   the lower-case hex of SHA-256 of `lichtbild-app`, a line feed, the
   server's `url` (below), a line feed and a fresh random salt (22 to 128
   unreserved characters).
3. The browser comes back to `redirect_uri` with `code` and `state`; the app
   checks `state`.
4. `POST /session` with `{"code", "code_verifier", "nonce_salt"}`.

The server recomputes the nonce from its own public URL. A code obtained
by an app that was talking to another address, such as a spoofed
announcement on the local network relaying the login, therefore fails the
nonce check at the real server. The app signs in only at the `url` the
server names; if that differs from the address it reached the server at,
it moves to `url` first.

### `GET /info` (no token)

```json
{
  "app": "lichtbild",
  "version": "0.13.0",
  "api": 1,
  "name": "Photos",
  "url": "https://photos.example/lichtbild",
  "login": {
    "issuer": "https://id.example",
    "client_id": "1234@lichtbild",
    "redirect_uri": "eu.pulseengine.lichtbild:/auth",
    "scopes": ["openid", "profile", "email"]
  }
}
```

`url` is the server's public URL in canonical form (lower-case scheme and
host, no default port, no trailing slash), `null` when it has no login.
`login` is `null` when the server has no app login configured; the app then
says the server does not accept the app yet.

### `POST /session` (no token)

Body `{"code": "...", "code_verifier": "...", "nonce_salt": "..."}`.
Answers `200 {"token": "...", "name": "alex", "expires": 1767225600}`
(`expires` in Unix seconds, 30 days). `400` for a malformed body, `401` when
the code or ID token is not accepted, `403` when the identity is not one of the
house's people, `502` when the provider cannot be reached.

### `DELETE /session`

Signs this token out. `204`.

### `GET /me`

`{"name": "alex", "libraries": ["alex", "sam"]}`: the libraries this person
may see, their own first.

## Items

An item is a photo or a video:

```json
{
  "id": 4711,
  "library": "alex",
  "taken": "2024-07-06T10:00:00",
  "date_estimated": false,
  "kind": "photo",
  "width": 4032,
  "height": 3024,
  "duration_ms": null,
  "fav": false,
  "live": null,
  "copies": 1,
  "thumb": "thumb/4711?h=9f2c...",
  "full": "original/4711"
}
```

- `taken` is local time as the camera recorded it, `YYYY-MM-DDTHH:MM:SS`,
  or empty when unknown. `date_estimated` is true when the date only comes
  from a file name or time stamp.
- `thumb`, `full` and the other media paths are relative to `{server}/`.
  `full` is a JPEG preview for HEIC photos and the original file otherwise
  (videos: the original, with byte ranges). They need the same Bearer token.
- `live`: for a Live Photo, the path of its clip (`original/{clip id}`, MOV or MP4); otherwise `null`.

### `GET /timeline`

Query: `who` (a library, or `all` for every library the person may see; the default is `all`, or their own library when that is the only one), `kind` (`photo` or
`video`), and for the next page `before` + `id` from the previous answer's
`next`. Newest first, at most 240 items.

`{"items": [Item, ...], "next": {"before": "2024-07-06T10:00:00", "id": 4711}}`;
`next` is `null` on the last page.

### `GET /items/{id}`

`{"item": Item, "place": "Lüneburg", "lat": 53.25, "lon": 10.41, "estimated_place": false}`.
`place`, `lat`, `lon` are `null` when the item has no position. `404` when
the item does not exist or the person may not see it.

### `PUT /items/{id}/fav`, `DELETE /items/{id}/fav`

Mark or unmark as this person's favourite. `204`.

### `GET /favourites`

`{"items": [Item, ...]}`, newest first.

### `GET /search?q=...`

Query: `q` (at most 200 characters), optional `who` and `kind`.
`{"items": [Item, ...], "looks": [Item, ...]}`: `items` are exact hits (words,
text in pictures, what was said, places, dates, names); `looks` are pictures
that show what the words describe.

## People and albums

### `GET /people`

`{"people": [{"id": 3, "name": "Paul", "photos": 120, "face": "face/4711/0"}]}`,
the named people this person has photos of.

### `GET /people/{id}/items`

`{"items": [Item, ...]}`.

### `GET /albums`

`{"albums": [{"id": 2, "name": "Summer", "items": 40, "cover": 4711, "mine": true, "shared": false}]}`.

### `GET /albums/{id}/items`

`{"items": [Item, ...]}`.

## Finding the server (REQ-NET-001)

With `LICHTBILD_MDNS` set to a name, the server announces itself on the local
network as `_lichtbild._tcp.local.` with that instance name and the TXT
records `url=<LICHTBILD_PUBLIC_URL>`, `api=1` and `v=<version>`. The app
takes the address only from the `url` TXT record, never from the
record's host and port (the announcing host may sit behind a proxy on
another name), lists what it finds, checks each with `GET {url}/api/v1/info`, and remembers
the servers it signed in to, so it still connects over a VPN, where mDNS does
not arrive. A server can also be added by typing its URL.

Instead of LICHTBILD_MDNS, a host that already runs an mDNS responder
(Avahi) can publish the same service and TXT records from a static service
file; two responders on one host should not both answer.

## Certificates

A house server often uses a certificate from its own certificate authority.
The apps trust the system's certificate authorities and, on Android, those
the user installed. The sign-in page opens in the system browser, which needs
the same trust. A connection that fails for a certificate says so in plain
words instead of a generic network error.
