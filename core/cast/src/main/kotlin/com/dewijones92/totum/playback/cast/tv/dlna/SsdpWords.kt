package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.playback.cast.discovery.SsdpDiscovery
import java.net.InetAddress

internal class SsdpWords(private val uuid: String, serviceTypes: List<String>) {
    val names = listOf("upnp:rootdevice", "uuid:$uuid", SsdpDiscovery.MEDIA_RENDERER_ST) + serviceTypes

    fun wantedBy(search: String): Search? {
        val lines = search.lines()
        if (!lines.first().startsWith("M-SEARCH ")) return null
        val said = lines.drop(1).filter { ':' in it }
            .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val wanted = said["st"].orEmpty()
        val matching = if (wanted == "ssdp:all") names else names.filter { it == wanted }
        val longestS = (said["mx"]?.toLongOrNull() ?: 0L).coerceIn(0L, LONGEST_WAIT_S)
        return Search(matching, longestS * MS_PER_S)
            .takeIf { matching.isNotEmpty() && "ssdp:discover" in said["man"].orEmpty() }
    }

    fun answer(name: String, address: InetAddress, servedAt: Int): ByteArray = packet(
        "HTTP/1.1 200 OK",
        "CACHE-CONTROL: max-age=$LASTS_S",
        "EXT:",
        "LOCATION: ${location(address, servedAt)}",
        "SERVER: ${RendererPort.SERVER}",
        "ST: $name",
        "USN: ${usn(name)}",
    )

    fun here(name: String, address: InetAddress, servedAt: Int): ByteArray = packet(
        NOTIFY,
        HOST,
        "CACHE-CONTROL: max-age=$LASTS_S",
        "LOCATION: ${location(address, servedAt)}",
        "NT: $name",
        "NTS: ssdp:alive",
        "SERVER: ${RendererPort.SERVER}",
        "USN: ${usn(name)}",
    )

    fun gone(name: String): ByteArray = packet(NOTIFY, HOST, "NT: $name", "NTS: ssdp:byebye", "USN: ${usn(name)}")

    private fun packet(vararg lines: String): ByteArray =
        lines.joinToString("\r\n", postfix = "\r\n\r\n").toByteArray()

    private fun usn(name: String) = if (name == "uuid:$uuid") name else "uuid:$uuid::$name"

    private fun location(address: InetAddress, servedAt: Int) =
        "http://${address.hostAddress}:$servedAt${RendererPort.DESCRIPTION}"

    class Search(val matching: List<String>, val longestMs: Long)

    private companion object {
        const val NOTIFY = "NOTIFY * HTTP/1.1"
        const val HOST = "HOST: ${SsdpDiscovery.MULTICAST_HOST}:${SsdpDiscovery.MULTICAST_PORT}"
        const val LASTS_S = 1_800
        const val LONGEST_WAIT_S = 5L
        const val MS_PER_S = 1_000L
    }
}
