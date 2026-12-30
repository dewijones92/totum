package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.TvDoor
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

internal class HomeNet(val card: NetworkInterface, val address: InetAddress) {
    companion object {
        fun all(): List<HomeNet> = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && it.supportsMulticast() }
                .mapNotNull(::of)
        } catch (e: IOException) {
            Diag.warn("tv-dlna", "dewidebug the network cards could not be read", e)
            emptyList()
        }

        private fun of(card: NetworkInterface): HomeNet? =
            card.inetAddresses.toList().firstOrNull { it is Inet4Address && TvDoor.isLocal(it) }
                ?.let { HomeNet(card, it) }
    }
}
