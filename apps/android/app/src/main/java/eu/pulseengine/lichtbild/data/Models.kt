package eu.pulseengine.lichtbild.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The JSON of lichtbild's API v1 (docs/api-v1.md). Unknown fields are ignored. */
val ApiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

@Serializable
data class LoginInfo(
    val issuer: String,
    val client_id: String,
    val redirect_uri: String,
    val scopes: List<String> = listOf("openid", "profile", "email"),
)

@Serializable
data class Info(
    val app: String,
    val version: String,
    val api: Int,
    val name: String = "lichtbild",
    /** The server's public URL; the app signs in only there. */
    val url: String? = null,
    val login: LoginInfo? = null,
)

@Serializable
data class SessionAnswer(val token: String, val name: String, val expires: Long)

@Serializable
data class Me(val name: String? = null, val libraries: List<String> = emptyList())

@Serializable
data class Item(
    val id: Long,
    val library: String,
    val taken: String = "",
    val date_estimated: Boolean = false,
    val kind: String = "photo",
    val width: Int = 0,
    val height: Int = 0,
    val duration_ms: Long? = null,
    val fav: Boolean = false,
    val live: String? = null,
    val copies: Int = 1,
    val thumb: String,
    val full: String,
) {
    val isVideo: Boolean get() = kind == "video"

    /** "2024-07" from the date taken; empty when unknown. */
    val month: String get() = taken.take(7).takeIf { it.length == 7 } ?: ""
}

@Serializable
data class Next(val before: String, val id: Long)

@Serializable
data class Page(val items: List<Item> = emptyList(), val next: Next? = null)

@Serializable
data class Items(val items: List<Item> = emptyList())

@Serializable
data class SearchAnswer(val items: List<Item> = emptyList(), val looks: List<Item> = emptyList())

@Serializable
data class Labeled(val label: String, val value: String)

@Serializable
data class FaceRow(
    val face: String,
    val key: Int = 0,
    val person: Long? = null,
    val name: String? = null,
    val confirmed: Boolean = false,
)

@Serializable
data class Thing(val name: String, val count: Int = 1)

@Serializable
data class Said(val start: Double, val end: Double = start, val text: String)

@Serializable
data class ItemDetail(
    val item: Item,
    val place: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val estimated_place: Boolean = false,
    val taken_offset: String? = null,
    val date_source: String = "",
    val camera: List<Labeled> = emptyList(),
    val faces: List<FaceRow> = emptyList(),
    val things: List<Thing> = emptyList(),
    val text: List<String> = emptyList(),
    val transcript: List<Said> = emptyList(),
    val copies: Int = 1,
)

@Serializable
data class LibraryCard(
    val who: String,
    val title: String,
    val count: Long = 0,
    val years: List<String>? = null,
    val latest: List<Item> = emptyList(),
)

@Serializable
data class BirthdayRow(val id: Long, val name: String, val turns: Int? = null, val items: List<Item> = emptyList())

@Serializable
data class HomeFeed(
    val libraries: List<LibraryCard> = emptyList(),
    val on_this_day: List<Item> = emptyList(),
    val birthdays: List<BirthdayRow> = emptyList(),
)

@Serializable
data class MonthRow(val month: String, val items: Int)

@Serializable
data class Months(val months: List<MonthRow> = emptyList())

@Serializable
data class RecentGroup(val day: String? = null, val items: List<Item> = emptyList())

@Serializable
data class Recent(val groups: List<RecentGroup> = emptyList())

@Serializable
data class TripRow(
    val from: String,
    val to: String,
    val places: List<String> = emptyList(),
    val items: Int = 0,
    val cover: String? = null,
)

@Serializable
data class Trips(val trips: List<TripRow> = emptyList())

@Serializable
data class EventRow(
    val from: String,
    val to: String,
    val place: String? = null,
    val items: Int = 0,
    val cover: String? = null,
    val people: List<String> = emptyList(),
)

@Serializable
data class Events(val events: List<EventRow> = emptyList())

@Serializable
data class CountryRow(val code: String, val name: String, val items: Int = 0, val days: Int = 0, val cover: String? = null)

@Serializable
data class Countries(val countries: List<CountryRow> = emptyList())

@Serializable
data class Changed(val changed: Int = 0)

@Serializable
data class Created(val id: Long)

@Serializable
data class PersonRow(val id: Long, val name: String, val photos: Int = 0, val face: String? = null)

@Serializable
data class People(val people: List<PersonRow> = emptyList())

@Serializable
data class AlbumRow(
    val id: Long,
    val name: String,
    val items: Int = 0,
    val cover: Long? = null,
    val mine: Boolean = true,
    val shared: Boolean = false,
)

@Serializable
data class Albums(val albums: List<AlbumRow> = emptyList())

@Serializable
data class ErrorAnswer(val error: String = "")
