package com.goodping.vpn.tunnel

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi

/**
 * Watches the network below the VPN, as v2rayNG does.
 *
 * From mobile data to Wi-Fi the new network comes while the old one is still there, so the core would
 * go on with a connection that leads nowhere. It has to start again then.
 *
 * @param onNetwork the network that the VPN is on now, or null for none. It says how much data costs.
 * @param onChange the VPN is on another network than before.
 */
@RequiresApi(Build.VERSION_CODES.P)
internal class NetworkMonitor(
    private val connectivity: ConnectivityManager,
    private val onNetwork: (Network?) -> Unit,
    private val onChange: () -> Unit,
) {
    private var last: Network? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val before = last
            last = network
            onNetwork(network)
            if (before != null && before != network) {
                onChange()
            }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = onNetwork(network)

        override fun onLost(network: Network) = onNetwork(null)
    }

    fun start() {
        // The default network would be the VPN itself, so the best one is asked for instead.
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .build()
        try {
            connectivity.requestNetwork(request, callback)
        } catch (e: RuntimeException) {
            // Too many requests, or a device that wants another permission. The VPN works without this.
            Log.w("GoodPing", "the network can't be watched: ${e.javaClass.simpleName}")
        }
    }

    fun stop() {
        try {
            connectivity.unregisterNetworkCallback(callback)
        } catch (_: IllegalArgumentException) {
            // It has never started.
        }
    }
}
