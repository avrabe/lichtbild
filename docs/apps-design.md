# Phone apps: design brief

The Android and iOS apps are how most of the household sees lichtbild, so
they must offer what the web pages offer and look like a current app on
each platform (REQ-APP-001). The first Android version was a thin API
client: a square grid, a plain viewer and four tabs. This brief replaces it.
Android follows Material 3 Expressive and the Android design guides
(developer.android.com/design); iOS follows the Human Interface Guidelines
with the same screens and features, on iOS 26 and later (Liquid Glass tab
bar and toolbars, the search tab). The Android app needs Android 10 or later.

Building: `apps/android` with Gradle; `apps/ios/Lichtbild.xcodeproj` with
Xcode, its logic in the `LichtbildKit` package (`swift test` on a Mac).
Debug builds of both reach a development server on the computer they run
on over plain HTTP (the emulator's 10.0.2.2, the simulator's localhost).

## Bar

- **Parity with the web app** for everything a household member does:
  browsing, memories, map, search, favourites, hiding, albums, naming
  people. Operator pages (status, duplicates, corrections) stay on the web.
- **Share and save**: send a photo or clip to another app, save it to the
  phone, set it as wallpaper.
- **Demo with real-looking pictures** from open media, never grey test
  patterns.

## Navigation

Four destinations in a navigation bar (rail on tablets,
`NavigationSuiteScaffold`; tab bar with sidebar on iPad):

| Tab | Holds |
| --- | --- |
| Photos | the timeline, with memories on top |
| Memories | On this day, birthdays, trips, events, recently added |
| Collections | favourites, albums, people, places (map, countries), videos, hidden |
| Search | search bar with suggestions, people chips, things, recent searches |

Search is also one tap away from the top bar of Photos.

## Photos

- A carousel of memory cards at the top (`HorizontalMultiBrowseCarousel`):
  On this day, a birthday today, the latest trip or event. Large rounded
  cards, title over a scrim.
- The grid is grouped by day under a month heading, the newest first.
  Small rounded corners, 2 dp gaps, with a badge for video length, Live and
  favourite.
- Pinch to switch density (about 3, 5 or 7 columns); the heading follows
  (day, month, year).
- A fast scroller on the right edge that shows the year and month while
  dragging.
- Long press starts selection, and dragging selects a range. A floating
  toolbar offers share, favourite, add to album and hide.
- The top bar collapses on scroll, holds search and the account menu, and
  has a filter for photos only, videos only or one library.
- Pull to refresh.

## Viewer

- Edge to edge on black. Tapping toggles the controls and system bars.
  The picture opens from its tile with a shared-element transition, and
  predictive back returns to it.
- Swipe between items, pinch and double tap to zoom; swipe down closes.
- A floating toolbar holds share, favourite, info and more (add to album,
  hide, save to phone, set as wallpaper). Swiping up or tapping info opens
  the details sheet (a side pane on tablets) with:
  - date and how it is known;
  - the place, with a small map (set a place when it has none);
  - the people recognised in it, each opening that person;
  - things seen, and text read in the picture;
  - camera, lens and exposure, the file and its size;
  - copies.
- Live Photos play while pressed. Videos have player controls and their
  transcript; tapping a line jumps there.

## Memories

- **On this day**: earlier years on today's date, one card per year.
- **Birthdays today**: the person's photos, titled with their name and age.
- **Trips**: cover, places and dates. A trip opens as its days and on the
  map.
- **Events**: cover, place, dates and up to three people.
- **Recently added**, grouped by the day it arrived.
- A slideshow from any memory.

## Collections

- Favourites, Videos and Recently added as large tiles.
- Albums with covers. Create, rename, delete and share albums the person
  owns; add and remove items.
- People as round portraits. A person page shows their photos, birthday and
  relations; name a face group, mark "not this person", or hide a person.
- Places: the map with clusters over the server's own map tiles, and a
  country list with flags.
- Hidden: what this person hid, to unhide.

## Search

A search bar with suggestions (people with counts, words, favourites). The
results show the exact hits first, then "Looks like" pictures. Chips for
people, things and places narrow the search.

## Look

- Material 3 Expressive: dynamic colour on Android 12 and later, and the
  house palette as the fallback.
- Emphasized type for headings. Spring motion from the motion scheme.
- Expressive shapes for people and covers.
- `LoadingIndicator` instead of spinners.
- A scrim behind any text or control over a picture.
- Touch targets of at least 48 dp. Contrast of at least 4.5:1 for text and
  3:1 for icons.
- Content descriptions for TalkBack and VoiceOver.

## API additions (v1, additive)

| Endpoint | Wraps |
| --- | --- |
| `GET /home` | library cards, on this day, birthdays (`home`) |
| `GET /recent` | `idx.recent` |
| `GET /days` | `day_items` (day, range, month-day) |
| `GET /trips`, `GET /events`, `GET /countries` | `trips_of`, `events_of`, `countries_page` data |
| `GET /items/{id}` (more fields) | exif, faces, things, text, transcript, copies |
| `GET /suggest` | the suggest core |
| `GET /people/{id}` | birthday, relations |
| `GET /hidden`, `PUT/DELETE /items/{id}/hidden` | hide, unhide |
| `PUT/DELETE /items/fav`, `/items/hidden` with ids | the bulk variants |
| `POST/PATCH/DELETE /albums…`, `PUT/DELETE /albums/{id}/items/{item}` | album changes |
| `PUT/DELETE /items/{id}/place` | `set_place` |
| `POST /people/{id}/…` | name, not, hide, rename, birthday, relate |

The map's clusters (`/map/clusters`) and tiles (`/map/tiles.pmtiles`) are
GET routes and already take the app's token.
