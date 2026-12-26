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

internal class TvAnnouncer(context: Context, private val onNetwork: (Boolean) -> Unit) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var said: NsdManager.RegistrationListener? = null
    private var about: NsdServiceInfo? = null

    private val networks = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = changed(true)

        override fun onLost(network: Network) = changed(false)

        private fun changed(there: Boolean) {
            main.post {
                if (about != null) {
                    Diag.log(TAG, "dewidebug the TV's network ${if (there) "is there" else "is gone"}")
                    onNetwork(there)
                    if (there) say() else hush()
                }
            }
        }
    }

    fun start(id: String, name: String, port: Int) {
        if (about != null) return
        about = NsdServiceInfo().apply {
            serviceName = name.take(NAME_CHARS)
            serviceType = TvWire.SERVICE_TYPE
            setPort(port)
            setAttribute("id", id)
            setAttribute("v", TvWire.VERSION.toString())
        }
        onNetwork(connectivity.activeNetwork != null)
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
            .onFailure { Diag.warn(TAG, "dewidebug this TV could not say that it is here", it) }
    }

    private fun hush() {
        said?.let { runCatching { nsd.unregisterService(it) } }
        said = null
    }

    private inner class Listener : NsdManager.RegistrationListener {
        override fun onServiceRegistered(info: NsdServiceInfo) {
            Diag.log(TAG, "dewidebug this TV says that it is here, as \"${info.serviceName}\"")
        }

        override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
            Diag.warn(TAG, "dewidebug this TV could not say that it is here (error $errorCode); again in a moment")
            main.postDelayed({ if (said === this) say() }, AGAIN_MS)
        }

        override fun onServiceUnregistered(info: NsdServiceInfo) = Unit

        override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
    }

    private companion object {
        const val TAG = "tv-receiver"
        const val NAME_CHARS = 40
        const val AGAIN_MS = 5_000L
    }
}
