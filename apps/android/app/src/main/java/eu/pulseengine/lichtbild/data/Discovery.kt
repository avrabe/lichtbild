package eu.pulseengine.lichtbild.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import java.util.concurrent.Executors
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** A server announced on the local network (REQ-NET-001). */
data class Found(val name: String, val url: String)

/** The DNS-SD type lichtbild announces. */
const val SERVICE_TYPE = "_lichtbild._tcp."

/**
 * The server's address from an announcement's TXT records. Only `url`
 * counts, never the record's host and port: the announcing host may sit
 * behind a proxy on another name (docs/api-v1.md).
 */
fun urlFromTxt(attrs: Map<String, ByteArray?>): String? {
    val raw = attrs["url"] ?: return null
    return normalizeServer(String(raw, Charsets.UTF_8))
}

/** Every lichtbild server announced on the local network, as found. */
fun discover(context: Context): Flow<List<Found>> = callbackFlow {
    val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    // Some phones drop multicast packets unless an app holds this lock.
    val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    val lock = wifi.createMulticastLock("lichtbild-discovery").apply {
        setReferenceCounted(false)
        acquire()
    }
    val found = linkedMapOf<String, Found>()
    val executor = Executors.newSingleThreadExecutor()
    val callbacks = mutableListOf<NsdManager.ServiceInfoCallback>()

    fun publish() {
        trySend(found.values.toList())
    }

    fun take(info: NsdServiceInfo) {
        val url = urlFromTxt(info.attributes) ?: return
        found[info.serviceName] = Found(info.serviceName, url)
        publish()
    }

    val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {}
        override fun onDiscoveryStopped(serviceType: String) {}
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}

        override fun onServiceFound(info: NsdServiceInfo) {
            if (Build.VERSION.SDK_INT >= 34) {
                val cb = object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                    override fun onServiceUpdated(updated: NsdServiceInfo) = take(updated)
                    override fun onServiceLost() {
                        found.remove(info.serviceName)
                        publish()
                    }
                    override fun onServiceInfoCallbackUnregistered() {}
                }
                synchronized(callbacks) { callbacks += cb }
                nsd.registerServiceInfoCallback(info, executor, cb)
            } else {
                @Suppress("DEPRECATION")
                nsd.resolveService(
                    info,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(i: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(resolved: NsdServiceInfo) = take(resolved)
                    },
                )
            }
        }

        override fun onServiceLost(info: NsdServiceInfo) {
            found.remove(info.serviceName)
            publish()
        }
    }
    publish()
    nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    awaitClose {
        runCatching { nsd.stopServiceDiscovery(listener) }
        if (Build.VERSION.SDK_INT >= 34) {
            synchronized(callbacks) { callbacks.forEach { runCatching { nsd.unregisterServiceInfoCallback(it) } } }
        }
        executor.shutdown()
        lock.release()
    }
}
