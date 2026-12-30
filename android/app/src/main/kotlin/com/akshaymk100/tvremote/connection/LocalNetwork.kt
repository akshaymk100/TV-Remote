package com.akshaymk100.tvremote.connection

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.Socket

/** Makes connections go over Wi-Fi or a cable, also when Android prefers mobile data for the internet. */
class LocalNetwork(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    fun bind(socket: Socket) {
        try {
            find()?.bindSocket(socket)
        } catch (_: IOException) {
            // A VPN can forbid this. The default route may still lead to the TV.
        }
    }

    @Suppress("DEPRECATION") // The replacement needs a callback that is registered all the time.
    private fun find(): Network? = connectivity.allNetworks.firstOrNull { network ->
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return@firstOrNull false
        !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }
}
