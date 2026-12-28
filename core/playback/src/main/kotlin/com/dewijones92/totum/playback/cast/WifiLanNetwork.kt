package com.dewijones92.totum.playback.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.JdkUpnpHttp
import com.dewijones92.totum.playback.cast.control.UpnpHttp
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

public object WifiLanNetwork {

    private const val TAG = "cast-discovery"

    @Suppress("DEPRECATION")
    public fun activeWifiNetwork(context: Context): Network? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        return runCatching {
            val candidates = cm.allNetworks.filter { net ->
                val caps = cm.getNetworkCapabilities(net)
                val iface = cm.getLinkProperties(net)?.interfaceName
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                    !CastAddress.isVpnInterface(iface)
            }
            candidates.firstOrNull { net ->
                cm.getLinkProperties(net)?.linkAddresses.orEmpty()
                    .any { it.address is Inet4Address && !it.address.isLoopbackAddress }
            } ?: candidates.firstOrNull()
        }.getOrNull()
    }

    public fun activeWifiInterface(
        context: Context,
        network: Network? = activeWifiNetwork(context),
    ): NetworkInterface? {
        val net = network ?: return null
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val wifiName = runCatching { cm.getLinkProperties(net)?.interfaceName }.getOrNull()
            ?.takeUnless(CastAddress::isVpnInterface)
            ?: return null
        return runCatching { NetworkInterface.getByName(wifiName) }.getOrNull()
    }

    public fun bindSocket(
        context: Context,
        socket: DatagramSocket,
        network: Network? = activeWifiNetwork(context),
    ) {
        val net = network ?: return
        runCatching { net.bindSocket(socket) }
            .onSuccess { Diag.log(TAG, "dewidebug bound SSDP socket to active non-VPN Wi-Fi network $net") }
            .onFailure { err -> Diag.warn(TAG, "dewidebug failed to bind SSDP socket to Wi-Fi $net: ${err.message}") }
    }

    public fun openConnection(
        context: Context,
        url: URL,
        network: Network? = activeWifiNetwork(context),
    ): HttpURLConnection {
        if (network != null) {
            val bound = runCatching { network.openConnection(url) as? HttpURLConnection }
                .onFailure { err ->
                    Diag.warn(TAG, "dewidebug Wi-Fi openConnection failed for ${url.host}: ${err.message}")
                }
                .getOrNull()
            if (bound != null) return bound
        }
        return url.openConnection() as HttpURLConnection
    }

    public fun upnpHttp(context: Context, timeoutMs: Int? = null): UpnpHttp {
        val appContext = context.applicationContext
        val opener: (URL) -> HttpURLConnection = { url -> openConnection(appContext, url) }
        return if (timeoutMs == null) {
            JdkUpnpHttp(openConnection = opener)
        } else {
            JdkUpnpHttp(timeoutMs = timeoutMs, openConnection = opener)
        }
    }
}
