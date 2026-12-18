package com.example.data.local

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

enum class ConnectionBannerState {
    NONE,
    OFFLINE,
    RECONNECTED
}

fun resolveConnectionTransition(
    previousOnline: Boolean?,
    currentOnline: Boolean
): ConnectionBannerState = when {
    !currentOnline -> ConnectionBannerState.OFFLINE
    previousOnline == false && currentOnline -> ConnectionBannerState.RECONNECTED
    else -> ConnectionBannerState.NONE
}

fun observeNetworkConnectivity(context: Context): Flow<Boolean> = callbackFlow {
    val appContext = context.applicationContext
    val connectivityManager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    if (connectivityManager == null) {
        trySend(true)
        awaitClose { }
        return@callbackFlow
    }

    fun isCurrentlyOnline(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    trySend(isCurrentlyOnline())

    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            trySend(true)
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            val hasInternet = networkCapabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_INTERNET
            )
            trySend(hasInternet)
        }

        override fun onLost(network: Network) {
            trySend(isCurrentlyOnline())
        }

        override fun onUnavailable() {
            trySend(false)
        }
    }

    try {
        connectivityManager.registerDefaultNetworkCallback(callback)
    } catch (_: Exception) {
        trySend(isCurrentlyOnline())
    }

    awaitClose {
        try {
            connectivityManager.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
            // Ignore if already unregistered
        }
    }
}.distinctUntilChanged()
