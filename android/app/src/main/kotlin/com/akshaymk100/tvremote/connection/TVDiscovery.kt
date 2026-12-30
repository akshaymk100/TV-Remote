package com.akshaymk100.tvremote.connection

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.Inet4Address
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Finds Android TVs on the Wi-Fi network. Use it from the main thread. */
class TVDiscovery(context: Context) {
    /** The names of the TVs, sorted. */
    var found by mutableStateOf(emptyList<String>())
        private set

    private val main = CoroutineScope(Dispatchers.Main)
    private val nsd = context.getSystemService(NsdManager::class.java)
    // Without this, some phones filter out the TVs' announcements to save power.
    private val multicast = context.applicationContext.getSystemService(WifiManager::class.java)
        ?.createMulticastLock("tv-discovery")?.apply { setReferenceCounted(false) }
    private var listener: Listener? = null

    /** Older Android versions can only look up one address at a time. */
    private val resolving = Mutex()

    fun start() {
        if (listener != null) return
        found = emptyList()
        multicast?.acquire()
        listener = Listener().also { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, it) }
    }

    fun stop() {
        val current = listener ?: return
        listener = null
        multicast?.release()
        try {
            nsd.stopServiceDiscovery(current)
        } catch (_: IllegalArgumentException) {
            // The search had failed to start.
        }
    }

    /** Looks up a TV's IP address, or returns null if it doesn't answer. */
    suspend fun resolve(name: String): String? = resolving.withLock {
        withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine { continuation ->
                val callback = object : NsdManager.ResolveListener {
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        if (continuation.isActive) continuation.resume(info.address)
                    }

                    override fun onResolveFailed(info: NsdServiceInfo, error: Int) {
                        if (continuation.isActive) continuation.resume(null)
                    }
                }
                val service = NsdServiceInfo().apply {
                    serviceName = name
                    serviceType = SERVICE_TYPE
                }
                @Suppress("DEPRECATION") // The replacement needs Android 14.
                nsd.resolveService(service, callback)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    continuation.invokeOnCancellation {
                        try {
                            nsd.stopServiceResolution(callback)
                        } catch (_: IllegalArgumentException) {
                            // It had just ended by itself.
                        }
                    }
                }
            }
        }
    }

    private val NsdServiceInfo.address: String?
        get() {
            @Suppress("DEPRECATION")
            val all = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) hostAddresses else listOfNotNull(host)
            return (all.find { it is Inet4Address } ?: all.firstOrNull())?.hostAddress
        }

    private inner class Listener : NsdManager.DiscoveryListener {
        override fun onServiceFound(info: NsdServiceInfo) = update { it + info.serviceName }
        override fun onServiceLost(info: NsdServiceInfo) = update { it - info.serviceName }
        override fun onDiscoveryStarted(type: String) {}
        override fun onDiscoveryStopped(type: String) {}
        override fun onStartDiscoveryFailed(type: String, error: Int) {}
        override fun onStopDiscoveryFailed(type: String, error: Int) {}

        private fun update(change: (Set<String>) -> Set<String>) {
            main.launch {
                if (listener === this@Listener) found = change(found.toSet()).sortedWith(String.CASE_INSENSITIVE_ORDER)
            }
        }
    }

    private companion object {
        const val SERVICE_TYPE = "_androidtvremote2._tcp"
    }
}
