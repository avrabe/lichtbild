package eu.pulseengine.lichtbild.data

import java.io.IOException
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

/** Why a request failed, in terms the screens can explain. */
sealed class ApiError(message: String) : Exception(message) {
    /** Not signed in, or the sign-in ended. */
    class SignedOut : ApiError("signed out")

    /** The server's certificate is not trusted on this phone. */
    class Untrusted(cause: Throwable) : ApiError("certificate not trusted: ${cause.message}")

    /** The server could not be reached (no network, wrong address, VPN off). */
    class Unreachable(cause: Throwable) : ApiError("unreachable: ${cause.message}")

    /** The server answered with an error. */
    class Http(val code: Int, val error: String) : ApiError("HTTP $code: $error")

    /** Something that is not lichtbild answered. */
    class NotLichtbild : ApiError("not a lichtbild server")
}

/** A certificate problem anywhere in the cause chain. */
fun isTlsTrust(t: Throwable): Boolean {
    var c: Throwable? = t
    while (c != null) {
        if (c is SSLHandshakeException || c is SSLPeerUnverifiedException ||
            c is CertPathValidatorException || c is CertificateException
        ) return true
        c = c.cause
    }
    return false
}

/** Map a transport failure to an [ApiError]. */
fun transportError(e: IOException): ApiError = when {
    isTlsTrust(e) -> ApiError.Untrusted(e)
    e is SSLException -> ApiError.Untrusted(e)
    e is UnknownHostException -> ApiError.Unreachable(e)
    else -> ApiError.Unreachable(e)
}

/**
 * The server's base URL as typed or announced: https assumed, no trailing
 * slash, no query. Null when it is not a usable address.
 */
fun normalizeServer(input: String, devHost: String? = null): String? {
    var s = input.trim()
    if (s.isEmpty()) return null
    if (!s.contains("://")) s = "https://$s"
    val u = s.toHttpUrlOrNull() ?: return null
    // Plain HTTP only to a development host (debug builds, the emulator's host).
    val dev = devHost != null && u.scheme == "http" && u.host == devHost
    if (u.scheme != "https" && !dev) return null
    val path = u.encodedPath.trimEnd('/')
    val port = if (u.port != HttpUrl.defaultPort(u.scheme)) ":${u.port}" else ""
    return "${u.scheme}://${u.host}$port$path"
}

/** The emulator's address for the computer it runs on. */
const val EMULATOR_HOST = "10.0.2.2"

/**
 * The nonce for signing in to the server at `server` (normalised):
 * lower-case hex of SHA-256("lichtbild-app" LF server LF salt). The server
 * recomputes it from its own URL, so a code obtained while talking to
 * another address is refused there (docs/api-v1.md).
 */
fun appNonce(server: String, salt: String): String =
    java.security.MessageDigest.getInstance("SHA-256")
        .digest("lichtbild-app\n$server\n$salt".toByteArray())
        .joinToString("") { "%02x".format(it) }

/** A fresh random salt for [appNonce]: 32 URL-safe characters. */
fun newSalt(): String {
    val b = ByteArray(24).also { java.security.SecureRandom().nextBytes(it) }
    return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b)
}

/** A media path from the API ("thumb/1?h=..") resolved against the server. */
fun mediaUrl(server: String, path: String): String = "$server/${path.trimStart('/')}"

/** Calls to one server's API v1, signed in with `token` when given. */
class Api(val server: String, private val http: OkHttpClient, private val token: String?) {
    private val base: HttpUrl = "$server/api/v1/".toHttpUrlOrNull()
        ?: throw IllegalArgumentException("bad server address")

    private fun url(path: String, query: Map<String, String?> = emptyMap()): HttpUrl {
        val b = base.newBuilder(path)!!
        for ((k, v) in query) if (v != null) b.addQueryParameter(k, v)
        return b.build()
    }

    private suspend fun <T> call(
        method: String,
        url: HttpUrl,
        body: RequestBody? = null,
        serializer: KSerializer<T>?,
    ): T? = withContext(Dispatchers.IO) {
        val rb = Request.Builder().url(url).method(method, body)
            .header("Accept", "application/json")
        token?.let { rb.header("Authorization", "Bearer $it") }
        val res = try {
            http.newCall(rb.build()).execute()
        } catch (e: IOException) {
            throw transportError(e)
        }
        res.use { r ->
            val text = r.body.string()
            if (r.code == 401 && token != null) throw ApiError.SignedOut()
            if (!r.isSuccessful) {
                val msg = runCatching { ApiJson.decodeFromString(ErrorAnswer.serializer(), text).error }
                    .getOrDefault("")
                throw ApiError.Http(r.code, msg)
            }
            if (serializer == null) return@withContext null
            try {
                ApiJson.decodeFromString(serializer, text)
            } catch (e: Exception) {
                throw ApiError.NotLichtbild()
            }
        }
    }

    private suspend fun <T> get(path: String, s: KSerializer<T>, q: Map<String, String?> = emptyMap()): T =
        call("GET", url(path, q), null, s)!!

    suspend fun info(): Info {
        val i = get("info", Info.serializer())
        if (i.app != "lichtbild") throw ApiError.NotLichtbild()
        return i
    }

    suspend fun signIn(code: String, verifier: String, salt: String): SessionAnswer {
        val body = buildJsonObject {
            put("code", code)
            put("code_verifier", verifier)
            put("nonce_salt", salt)
        }.toString().toRequestBody(JSON)
        return call("POST", url("session"), body, SessionAnswer.serializer())!!
    }

    suspend fun signOut() {
        call<Unit>("DELETE", url("session"), null, null)
    }

    suspend fun me(): Me = get("me", Me.serializer())

    suspend fun timeline(next: Next?, kind: String? = null): Page = get(
        "timeline",
        Page.serializer(),
        mapOf("before" to next?.before, "id" to next?.id?.toString(), "kind" to kind),
    )

    suspend fun item(id: Long): ItemDetail = get("items/$id", ItemDetail.serializer())

    suspend fun setFav(id: Long, fav: Boolean) {
        call<Unit>(if (fav) "PUT" else "DELETE", url("items/$id/fav"), if (fav) EMPTY else null, null)
    }

    suspend fun favourites(): Items = get("favourites", Items.serializer())

    suspend fun search(q: String): SearchAnswer = get("search", SearchAnswer.serializer(), mapOf("q" to q))

    suspend fun people(): People = get("people", People.serializer())

    suspend fun personItems(id: Long): Items = get("people/$id/items", Items.serializer())

    suspend fun albums(): Albums = get("albums", Albums.serializer())

    suspend fun albumItems(id: Long): Items = get("albums/$id/items", Items.serializer())

    suspend fun home(): HomeFeed = get("home", HomeFeed.serializer())

    suspend fun months(kind: String? = null): Months = get("months", Months.serializer(), mapOf("kind" to kind))

    suspend fun recent(): Recent = get("recent", Recent.serializer())

    /** One day (`from` = `to`), a run of days, or one day in every year (`md`). */
    suspend fun days(from: String? = null, to: String? = null, md: String? = null): Items =
        get("days", Items.serializer(), mapOf("from" to from, "to" to to, "md" to md))

    suspend fun trips(): Trips = get("trips", Trips.serializer())

    suspend fun events(): Events = get("events", Events.serializer())

    suspend fun countries(): Countries = get("countries", Countries.serializer())

    suspend fun hidden(): Items = get("hidden", Items.serializer())

    suspend fun setHidden(id: Long, hidden: Boolean) {
        call<Unit>(if (hidden) "PUT" else "DELETE", url("items/$id/hidden"), if (hidden) EMPTY else null, null)
    }

    private fun idsBody(ids: List<Long>, extra: Pair<String, Boolean>? = null, name: String? = null): RequestBody =
        buildJsonObject {
            put("ids", kotlinx.serialization.json.JsonArray(ids.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            extra?.let { put(it.first, it.second) }
            name?.let { put("name", it) }
        }.toString().toRequestBody(JSON)

    suspend fun setFavMany(ids: List<Long>, fav: Boolean): Changed =
        call("POST", url("items/fav"), idsBody(ids, "fav" to fav), Changed.serializer())!!

    suspend fun setHiddenMany(ids: List<Long>, hidden: Boolean): Changed =
        call("POST", url("items/hidden"), idsBody(ids, "hidden" to hidden), Changed.serializer())!!

    suspend fun newAlbum(name: String, ids: List<Long>): Created =
        call("POST", url("albums"), idsBody(ids, name = name), Created.serializer())!!

    suspend fun addToAlbum(album: Long, ids: List<Long>): Changed =
        call("POST", url("albums/$album/items"), idsBody(ids), Changed.serializer())!!

    suspend fun removeFromAlbum(album: Long, ids: List<Long>): Changed =
        call("POST", url("albums/$album/remove"), idsBody(ids), Changed.serializer())!!

    suspend fun changeAlbum(album: Long, name: String? = null, shared: Boolean? = null) {
        val body = buildJsonObject {
            name?.let { put("name", it) }
            shared?.let { put("shared", it) }
        }.toString().toRequestBody(JSON)
        call<Unit>("PATCH", url("albums/$album"), body, null)
    }

    suspend fun deleteAlbum(album: Long) {
        call<Unit>("DELETE", url("albums/$album"), null, null)
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        private val EMPTY = ByteArray(0).toRequestBody(null)
    }
}
