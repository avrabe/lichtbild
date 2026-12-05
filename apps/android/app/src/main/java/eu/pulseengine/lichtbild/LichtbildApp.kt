package eu.pulseengine.lichtbild

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import eu.pulseengine.lichtbild.data.Api
import eu.pulseengine.lichtbild.data.SavedServer
import eu.pulseengine.lichtbild.data.ServerStore
import eu.pulseengine.lichtbild.data.TokenCipher
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import okhttp3.Interceptor
import okhttp3.OkHttpClient

/** The open server and its token, when signed in. */
data class Signed(val server: SavedServer, val token: String)

class LichtbildApp : Application(), SingletonImageLoader.Factory {
    lateinit var store: ServerStore
        private set

    private val signedState = MutableStateFlow<Signed?>(null)

    /** Who is signed in where; null on the server list. */
    val signed: StateFlow<Signed?> get() = signedState

    private val scope = CoroutineScope(SupervisorJob())

    /**
     * Adds the token only to requests for the open server, so a picture or
     * link that points elsewhere never carries it.
     */
    private val bearer = Interceptor { chain ->
        val req = chain.request()
        val s = signedState.value
        val url = req.url.toString()
        if (s != null && req.header("Authorization") == null &&
            (url == s.server.url || url.startsWith(s.server.url + "/"))
        ) {
            chain.proceed(req.newBuilder().header("Authorization", "Bearer ${s.token}").build())
        } else {
            chain.proceed(req)
        }
    }

    /** Plain client: the API sets its own token. */
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /** For pictures and clips of the open server. */
    val mediaHttp: OkHttpClient by lazy { http.newBuilder().addInterceptor(bearer).build() }

    override fun onCreate() {
        super.onCreate()
        store = ServerStore(this)
        scope.launch {
            combine(store.servers, store.current) { list, cur ->
                val s = list.find { it.url == cur } ?: return@combine null
                if (s.expires * 1000 < System.currentTimeMillis()) return@combine null
                val token = TokenCipher.open(s.sealedToken) ?: return@combine null
                Signed(s, token)
            }.collect { signedState.value = it }
        }
    }

    /** The API of the open server, signed in. */
    fun api(): Api? = signed.value?.let { Api(it.server.url, http, it.token) }

    /** The API of any server, not signed in (info and sign-in). */
    fun openApi(url: String): Api = Api(url, http, null)

    /**
     * Forget every picture: on signing out or removing a server, nothing of
     * that account stays on the phone.
     */
    fun forgetPictures() {
        coil3.SingletonImageLoader.get(this).let {
            it.memoryCache?.clear()
            it.diskCache?.clear()
        }
        cacheDir.resolve("shared").deleteRecursively()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { mediaHttp })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("thumbs"))
                    .maxSizeBytes(512L * 1024 * 1024)
                    .build()
            }
            .build()
}
