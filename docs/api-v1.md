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
it moves to `url` first. Before the first sign-in to a server it has not signed in to
before, the app shows that server's address and the sign-in page's host
and asks the person to confirm: the app's client has no secret, so an
impostor that answered could still read the code it relays, and could name
a sign-in page of its own.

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

What the web viewer's panels show:

```json
{
  "item": Item,
  "place": "Lüneburg", "lat": 53.25, "lon": 10.41, "estimated_place": false,
  "taken_offset": "+02:00", "date_source": "exif",
  "camera": [{"label": "Camera", "value": "..."}],
  "faces": [{"face": "face/4711/0", "key": 0, "person": 3, "name": "Paul", "confirmed": true}],
  "things": [{"name": "dog", "count": 2}],
  "text": ["lines read in the picture"],
  "transcript": [{"start": 0.0, "end": 2.5, "text": "what was said"}],
  "copies": 1
}
```

`place`, `lat`, `lon` are `null` when the item has no position. A face's
`person` and `name` are `null` while it is not named (or names someone the
person has no photos of); hidden people's faces are left out. Lists are empty
when there is nothing (videos have no faces, photos no transcript). `404` when
the item does not exist or the person may not see it.

### `PUT /items/{id}/hidden`, `DELETE /items/{id}/hidden`

Hide for this person only, or show again. `204`.

### `POST /items/hidden`, `POST /items/fav`

Body `{"ids": [...], "hidden": true}` or `{"ids": [...], "fav": true}` (at
most 2000 ids). Items the person may not see are left alone. Answers
`{"changed": n}`.

### `GET /hidden`

`{"items": [Item, ...]}`: what this person hid, newest first.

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

### Changing albums

Only the album's owner changes it; for anyone else it answers `404`.

- `POST /albums` with `{"name": "...", "ids": [...]}` (ids optional):
  answers `201 {"id": 7}`.
- `PATCH /albums/{id}` with `{"name": "...", "shared": true}` (either
  field): rename, or share with the household. `204`.
- `DELETE /albums/{id}`: the album goes, its pictures stay. `204`.
- `POST /albums/{id}/items` and `POST /albums/{id}/remove` with
  `{"ids": [...]}`: add or take out. `{"changed": n}`.

## Memories

### `GET /home`

What the web's home page shows:

```json
{
  "libraries": [{"who": "alex", "title": "alex", "count": 1200, "years": ["2009", "2026"], "latest": [Item]}],
  "on_this_day": [Item],
  "birthdays": [{"id": 3, "name": "Paul", "turns": 7, "items": [Item]}]
}
```

`on_this_day` holds earlier years' pictures of today's month and day;
`birthdays` the named people whose birthday is today (`turns` is `null`
when the year is unknown).

### `GET /months?who&kind`

`{"months": [{"month": "2024-07", "items": 31}]}`, newest first: what the
timeline holds, for a date scrubber.

### `GET /recent`

`{"groups": [{"day": "2026-12-04", "items": [Item]}]}`: what the last scans
brought in, by the day it was indexed, newest first.

### `GET /days?who&day` or `?from&to` or `?md`

`{"items": [Item, ...]}`: one day (`day=YYYY-MM-DD`), a run of days (`from`,
`to`; a trip or an event) or one day in every year (`md=MM-DD`). `400` for
anything else.

### `GET /trips`

`{"trips": [{"from": "2024-07-01", "to": "2024-07-14", "places": ["..."], "items": 320, "cover": "thumb/4711?h=..."}]}`,
runs of days away from home, newest first. A trip's pictures come from
`/days?from&to`.

### `GET /events`

`{"events": [{"from": "2024-07-06T10:00:00", "to": "2024-07-06T13:20:00", "place": "...", "items": 40, "cover": "thumb/...", "people": ["Paul"]}]}`,
newest first. Its pictures come from `/days` with the event's days.

### `GET /countries`

`{"countries": [{"code": "DE", "name": "Germany", "items": 900, "days": 120, "cover": "thumb/..."}]}`,
by the nearest town of each picture with a position, most pictures first;
empty without offline place names.

### The map

The web map's clusters (`GET /map/clusters?z&bbox&who&kind&from&to&country`)
and its tiles (`GET /map/tiles.pmtiles`, with byte ranges) take the app's
token like the media paths.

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
