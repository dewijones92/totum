package com.dewijones92.totum.playback.cast

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.PowerManager
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import java.io.File
import java.net.Inet4Address

public object CastVpnCheck {
    public fun isVpnActive(context: Context): Boolean =
        CastAddress.isVpnActive(snapshotNetworks(context))

    public fun isVpnBlockingLan(context: Context): Boolean {
        val networks = snapshotNetworks(context)
        val address = CastAddress.choose(networks) ?: return false
        val relay = CastAddress.relayFor(address, networks, HomeServerAuth.homeHost())
        return relay == null && CastAddress.vpnCarries(address, networks)
    }

    internal fun snapshotNetworks(context: Context): List<CastNetwork> {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()

        @Suppress("DEPRECATION")
        return cm.allNetworks.map { network ->
            val caps = cm.getNetworkCapabilities(network)
            val link = cm.getLinkProperties(network)
            CastNetwork(
                wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
                ethernet = caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true,
                vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
                ipv4 = link?.linkAddresses.orEmpty().map { it.address }
                    .filter { it is Inet4Address && !it.isLoopbackAddress }.mapNotNull { it.hostAddress },
                routes = link?.routes.orEmpty()
                    .filter { it.type == android.net.RouteInfo.RTN_UNICAST && it.destination.address is Inet4Address }
                    .map { it.destination.toString() },
                interfaceName = link?.interfaceName,
            )
        }
    }
}

internal class CastHost(private val context: Context) : CastHostPort {

    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    override var vpnInTheWay: Boolean = false
        private set

    override fun baseUrl(port: Int): String? {
        override()?.let {
            Diag.log("cast", "advertising the debug address $it (from ${OVERRIDE_FILE})")
            return it
        }
        val networks = CastVpnCheck.snapshotNetworks(context)
        if (networks.isEmpty()) return null
        val address = CastAddress.choose(networks)
        Diag.log(
            "cast",
            "address for the TV: ${address ?: "none"} from ${networks.size} network(s) " +
                "[${networks.joinToString("; ") { it.label }}]",
        )
        if (address == null) {
            Diag.warn("cast", "no IPv4 address on Wi-Fi or Ethernet (a VPN's does not count) to advertise to the TV")
            return null
        }
        return reachableBase(address, port, networks)
    }

    private fun reachableBase(address: String, port: Int, networks: List<CastNetwork>): String {
        val choice = CastAddress.chooseRelay(address, networks, HomeServerAuth.homeHost())
        val relay = choice.relay?.takeIf { port == CastStreamServer.DEFAULT_PORT }
        val base = relay?.baseUrl ?: "http://$address:$port"
        val portNote = if (choice.relay != null && relay == null) "; the relay only reaches the default port" else ""
        Diag.log("cast", "dewidebug address choice for port $port: $base because ${choice.reason}$portNote")
        vpnInTheWay = relay == null && CastAddress.vpnCarries(address, networks)
        when {
            relay != null -> Diag.log(
                "cast",
                "the home VPN routes $address's network, so the TV is given the home server's relay " +
                    "${relay.baseUrl}, which reaches this phone at ${relay.viaTunnelAddress}:$port through the tunnel",
            )
            vpnInTheWay -> Diag.warn(
                "cast",
                "a VPN routes $address's network, so the TV's requests may be answered into the tunnel and never " +
                    "reach it; turning the VPN off, or excluding Totum from it, lets the TV fetch",
            )
        }
        return base
    }

    private fun override(): String? {
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (!debuggable) return null
        return File(
            context.filesDir,
            OVERRIDE_FILE
        ).takeIf { it.exists() }?.readText()?.trim()?.trimEnd('/')?.ifEmpty { null }
    }

    @SuppressLint("WakelockTimeout", "Wakelock")
    @Synchronized
    override fun hold(active: Boolean) {
        if (active && wakeLock == null) {
            wakeLock = context.getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "totum:cast-stream")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            @Suppress("DEPRECATION")
            wifiLock = context.applicationContext.getSystemService(WifiManager::class.java)
                ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "totum:cast-stream")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            Diag.log("cast", "holding a wake lock and a Wi-Fi lock while the TV streams from the phone")
        } else if (!active && wakeLock != null) {
            runCatching { wakeLock?.release() }
            runCatching { wifiLock?.release() }
            wakeLock = null
            wifiLock = null
            Diag.log("cast", "released the wake and Wi-Fi locks")
        }
    }

    private companion object {
        const val OVERRIDE_FILE = "cast-base-url.txt"
    }
}
