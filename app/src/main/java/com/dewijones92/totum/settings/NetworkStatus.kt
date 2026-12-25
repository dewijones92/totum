package com.dewijones92.totum.settings

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.core.content.getSystemService
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.Connectivity
import com.dewijones92.totum.data.download.SharedConnectivity
import com.dewijones92.totum.data.download.Signal
import com.dewijones92.totum.data.network.LinkObservation
import com.dewijones92.totum.data.network.lookAtTheLink
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Tells whether the active connection is metered (mobile data / hotspot) vs
 * unmetered (Wi-Fi), so playback can apply the right quality cap. Errs toward
 * "metered" (the data-saving side) when the state is unknown.
 */
class NetworkStatus(private val context: Context) {

    fun look(): LinkObservation {
        val cm = context.getSystemService<ConnectivityManager>() ?: return LinkObservation.NO_LINK
        return lookAtTheLink({ cm.activeNetwork }) { network -> cm.getNetworkCapabilities(network)?.observed() }
    }

    fun signal(): Signal = look().let { Signal(online = it.online, metered = it.metered) }

    /** Whether there is a validated connection right now — actually reaching the internet. */
    fun isOnline(): Boolean = look().online

    fun downstreamKbps(): Int? = look().downstreamKbps

    private fun NetworkCapabilities.observed() = LinkObservation(
        online = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        metered = !hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
        downstreamKbps = linkDownstreamBandwidthKbps.takeIf { it > 0 },
    )

    /**
     * Suspends until there is a validated connection, returning at once when there already
     * is one.
     *
     * A callback rather than a poll, so playback resumes the moment the signal returns
     * instead of up to an interval later — coming out of a tunnel, that difference is the
     * whole user experience. VALIDATED specifically: `AVAILABLE` fires while a captive
     * portal or a still-associating Wi-Fi is technically "connected" but cannot carry a
     * byte, and resuming into that just fails again and spends a retry.
     */
    fun onlineChanges(): Flow<Boolean> = sharedWatch(context).changes().map { it.online }.distinctUntilChanged()

    fun signalChanges(): Flow<Signal> = sharedWatch(context).changes()

    private fun systemSignals(): Flow<Signal> = callbackFlow {
        val read = { signal() }
        val cm = context.getSystemService<ConnectivityManager>()
        if (cm == null) {
            send(read())
            awaitClose()
            return@callbackFlow
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(read())
            }

            override fun onLost(network: Network) {
                trySend(read())
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(read())
            }
        }
        send(read())
        val registered = runCatching { cm.registerDefaultNetworkCallback(callback) }
            .onFailure {
                Diag.warn(
                    "network",
                    "dewidebug the system refused the network callback; waiters fall back to re-reading the " +
                        "connection every 30 s",
                    it,
                )
            }
            .isSuccess
        awaitClose { if (registered) runCatching { cm.unregisterNetworkCallback(callback) } }
    }.distinctUntilChanged()

    private companion object {
        private val lock = Any()

        @Volatile
        private var watch: Connectivity? = null

        private val watchScope = CoroutineScope(
            SupervisorJob() + Dispatchers.Default +
                CoroutineExceptionHandler { _, error ->
                    Diag.warn("network", "the shared network watch failed", error)
                },
        )

        fun sharedWatch(context: Context): Connectivity = watch ?: synchronized(lock) {
            watch ?: SharedConnectivity(SystemConnectivity(NetworkStatus(context.applicationContext)), watchScope)
                .also { watch = it }
        }
    }

    private class SystemConnectivity(private val status: NetworkStatus) : Connectivity {
        override fun now(): Signal = status.signal()

        override fun changes(): Flow<Signal> = status.systemSignals()
    }

    suspend fun awaitOnline() {
        if (isOnline()) return
        val cm = context.getSystemService<ConnectivityManager>() ?: return
        Diag.log("playback", "waiting for a validated network")
        var registered: ConnectivityManager.NetworkCallback? = null
        try {
            suspendCancellableCoroutine { continuation ->
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                }
                registered = callback
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    .build()
                cm.registerNetworkCallback(request, callback)
                // Registering is not instant, so a network that arrived in between would
                // otherwise be missed and the wait would hang until the next change.
                if (isOnline() && continuation.isActive) continuation.resume(Unit)
            }
        } finally {
            // Unregistered on EVERY exit, not just cancellation: a callback left behind
            // outlives the wait it belonged to and would resume a later, unrelated one.
            registered?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        }
    }
}
