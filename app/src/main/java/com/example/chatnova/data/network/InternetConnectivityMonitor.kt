package com.example.chatnova.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper

class InternetConnectivityMonitor(
    context: Context,
    private val onChanged: (Boolean) -> Unit
) {
    private val connectivityManager =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = publishCurrentState()
        override fun onLost(network: Network) = publishCurrentState()
        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) = publishCurrentState()
    }

    fun start() {
        if (registered) return
        registered = true
        publishCurrentState()
        runCatching {
            connectivityManager.registerDefaultNetworkCallback(callback)
        }.onFailure {
            registered = false
        }
    }

    fun stop() {
        if (!registered) return
        runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        registered = false
    }

    private fun publishCurrentState() {
        val network = connectivityManager.activeNetwork
        val capabilities =
            network?.let(connectivityManager::getNetworkCapabilities)
        val hasInternet = capabilities?.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_INTERNET
        ) == true && capabilities.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_VALIDATED
        )
        mainHandler.post { onChanged(hasInternet) }
    }
}
