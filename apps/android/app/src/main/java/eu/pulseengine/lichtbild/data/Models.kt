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
data class ItemDetail(
    val item: Item,
    val place: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val estimated_place: Boolean = false,
)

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
