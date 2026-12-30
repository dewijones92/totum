package com.dewijones92.totum.tv

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.TvWire
import java.text.BreakIterator

internal class TvAnnouncer(
    context: Context,
    private val onBack: () -> Unit,
    private val onNetwork: (TvNetwork) -> Unit,
) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var said: NsdManager.RegistrationListener? = null
    private var about: NsdServiceInfo? = null
    private var tries = 0

    private val networks = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = changed(true)

        override fun onLost(network: Network) = changed(false)

        private fun changed(there: Boolean) {
            main.post {
                if (about != null) {
                    Diag.log(TAG, "dewidebug the TV's network ${if (there) "is there" else "is gone"}")
                    tries = 0
                    onNetwork(if (there) TvNetwork.THERE else TvNetwork.NONE)
                    if (there) say() else hush()
                    if (there) onBack()
                }
            }
        }
    }

    fun start(id: String, name: String, port: Int) {
        if (about != null) return
        about = NsdServiceInfo().apply {
            serviceName = announcedName(name)
            serviceType = TvWire.SERVICE_TYPE
            setPort(port)
            setAttribute("id", id)
            setAttribute("v", TvWire.VERSION.toString())
        }
        onNetwork(if (connectivity.activeNetwork != null) TvNetwork.THERE else TvNetwork.NONE)
        connectivity.registerDefaultNetworkCallback(networks)
    }

    fun stop() {
        if (about == null) return
        about = null
        runCatching { connectivity.unregisterNetworkCallback(networks) }
        hush()
    }

    private fun say() {
        hush()
        val service = about ?: return
        val listener = Listener()
        said = listener
        runCatching { nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { failed(listener, it.toString()) }
    }

    private fun failed(which: Listener, why: String) {
        main.post {
            if (said !== which) return@post
            tries++
            if (tries <= TRIES_IN_SILENCE || tries % LOGGED_EVERY == 0) {
                Diag.warn(TAG, "dewidebug this TV could not say that it is here ($why, try $tries); again in a moment")
            }
            if (tries >= TRIES_IN_SILENCE) onNetwork(TvNetwork.NOT_HEARD)
            main.postDelayed({ if (said === which) say() }, AGAIN_MS)
        }
    }

    private fun hush() {
        said?.let { runCatching { nsd.unregisterService(it) } }
        said = null
    }

    private inner class Listener : NsdManager.RegistrationListener {
        override fun onServiceRegistered(info: NsdServiceInfo) {
            Diag.log(TAG, "dewidebug this TV says that it is here, as \"${info.serviceName}\"")
            main.post {
                if (said === this) {
                    tries = 0
                    onNetwork(TvNetwork.THERE)
                }
            }
        }

        override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) = failed(this, "error $errorCode")

        override fun onServiceUnregistered(info: NsdServiceInfo) = Unit

        override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
    }

    private companion object {
        const val TAG = "tv-receiver"
        const val AGAIN_MS = 5_000L
        const val TRIES_IN_SILENCE = 3
        const val LOGGED_EVERY = 60
    }
}

internal fun announcedName(name: String): String {
    val characters = BreakIterator.getCharacterInstance().apply { setText(name) }
    val fits = generateSequence(characters.next()) { characters.next() }
        .takeWhile { it != BreakIterator.DONE && name.substring(0, it).toByteArray().size <= NAME_BYTES }
        .lastOrNull() ?: 0
    return name.substring(0, fits).trim()
}

private const val DNS_LABEL_BYTES = 63
private const val ROOM_FOR_A_NUMBER = 5
internal const val NAME_BYTES = DNS_LABEL_BYTES - ROOM_FOR_A_NUMBER
