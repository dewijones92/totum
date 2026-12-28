package com.dewijones92.totum.playback.cast.discovery

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.JdkUpnpHttp
import com.dewijones92.totum.playback.cast.control.UpnpDevice
import com.dewijones92.totum.playback.cast.control.UpnpHttp
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI

public data class SsdpLocation(
    public val location: String,
    public val usn: String?,
    public val st: String?,
)

public object SsdpDiscovery {

    public const val MULTICAST_HOST: String = "239.255.255.250"
    public const val MULTICAST_PORT: Int = 1900
    public const val MEDIA_RENDERER_ST: String = "urn:schemas-upnp-org:device:MediaRenderer:1"
    public const val AV_TRANSPORT_ST: String = "urn:schemas-upnp-org:service:AVTransport:1"

    private val SEARCH_TARGETS: List<String> = listOf(MEDIA_RENDERER_ST, AV_TRANSPORT_ST)
    private const val TAG = "cast-discovery"
    private const val DEFAULT_MX_SECONDS = 2
    private const val DEFAULT_TIMEOUT_MS = 2_500L
    private const val SOCKET_STEP_MS = 250
    private const val BUFFER_BYTES = 4_096
    private const val DEFAULT_HTTP_PORT = 80
    private const val MULTICAST_TTL = 2
    private val HTTP_OK = 200..299

    public fun buildSearchPacket(
        mxSeconds: Int = DEFAULT_MX_SECONDS,
        searchTarget: String = MEDIA_RENDERER_ST,
    ): ByteArray {
        val mx = mxSeconds.coerceAtLeast(1)
        val packet = buildString {
            append("M-SEARCH * HTTP/1.1\r\n")
            append("HOST: $MULTICAST_HOST:$MULTICAST_PORT\r\n")
            append("MAN: \"ssdp:discover\"\r\n")
            append("MX: $mx\r\n")
            append("ST: $searchTarget\r\n")
            append("\r\n")
        }
        return packet.toByteArray(Charsets.US_ASCII)
    }

    public fun parseResponse(raw: String): SsdpLocation? {
        val lines = raw.split("\r\n", "\n")
        if (lines.isEmpty()) return null
        val headers = mutableMapOf<String, String>()
        for (index in 1 until lines.size) {
            val line = lines[index]
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            if (value.isNotEmpty() && key !in headers) {
                headers[key] = value
            }
        }
        val location = headers["location"] ?: return null
        return SsdpLocation(
            location = location,
            usn = headers["usn"],
            st = headers["st"],
        )
    }

    /** Null when no search could be made, which is not the same as a search that nobody answered. */
    public fun scan(
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        http: UpnpHttp = JdkUpnpHttp(),
        bindInterface: NetworkInterface? = null,
        bindSocket: (DatagramSocket) -> Unit = {},
    ): List<DiscoveredDevice>? = scanTarget(
        target = InetSocketAddress(InetAddress.getByName(MULTICAST_HOST), MULTICAST_PORT),
        timeoutMs = timeoutMs,
        http = http,
        bindInterface = bindInterface,
        bindSocket = bindSocket,
    )

    internal fun scanTarget(
        target: InetSocketAddress,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        http: UpnpHttp = JdkUpnpHttp(),
        mxSeconds: Int = DEFAULT_MX_SECONDS,
        bindInterface: NetworkInterface? = null,
        bindSocket: (DatagramSocket) -> Unit = {},
    ): List<DiscoveredDevice>? {
        val locations = linkedMapOf<String, SsdpLocation>()
        Diag.log(
            TAG,
            "dewidebug SSDP scan start target=${target.hostString}:${target.port} " +
                "iface=${bindInterface?.name ?: "default"} timeoutMs=$timeoutMs",
        )
        try {
            openSocket(bindInterface, bindSocket).use { socket ->
                for (st in SEARCH_TARGETS) {
                    val payload = buildSearchPacket(mxSeconds, searchTarget = st)
                    socket.send(DatagramPacket(payload, payload.size, target))
                }
                val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(0L)
                collectReplies(socket, deadline, locations)
            }
        } catch (e: IOException) {
            Diag.warn(TAG, "dewidebug SSDP scan socket error after ${locations.size} location(s): ${e.message}", e)
            if (locations.isEmpty()) return null
        }
        val devices = locations.values.mapNotNull { describeRenderer(it, http) }
        Diag.log(
            TAG,
            "dewidebug SSDP scan finished: ${locations.size} location(s), ${devices.size} AVTransport renderer(s)",
        )
        return devices
    }

    private fun openSocket(
        bindInterface: NetworkInterface?,
        bindSocket: (DatagramSocket) -> Unit,
    ): DatagramSocket {
        val socket = if (bindInterface == null) {
            DatagramSocket()
        } else {
            runCatching {
                MulticastSocket().apply {
                    networkInterface = bindInterface
                    timeToLive = MULTICAST_TTL
                }
            }.onFailure { err ->
                Diag.warn(TAG, "dewidebug SSDP failed to bind multicast to ${bindInterface.name}: ${err.message}")
            }.getOrElse { DatagramSocket() }
        }
        runCatching { bindSocket(socket) }.onFailure { err ->
            Diag.warn(TAG, "dewidebug SSDP bindSocket hook failed: ${err.message}")
        }
        return socket
    }

    private fun collectReplies(
        socket: DatagramSocket,
        deadline: Long,
        locations: MutableMap<String, SsdpLocation>,
    ) {
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0L) return
            socket.soTimeout = remaining.coerceAtMost(SOCKET_STEP_MS.toLong()).toInt().coerceAtLeast(1)
            val packet = DatagramPacket(buffer, buffer.size)
            val received = try {
                socket.receive(packet)
                true
            } catch (_: SocketTimeoutException) {
                false
            }
            if (received) recordReply(packet, locations)
        }
    }

    private fun recordReply(packet: DatagramPacket, locations: MutableMap<String, SsdpLocation>) {
        val text = String(packet.data, packet.offset, packet.length, Charsets.ISO_8859_1)
        val parsed = parseResponse(text) ?: return
        if (parsed.location !in locations) {
            locations[parsed.location] = parsed
            Diag.log(
                TAG,
                "dewidebug SSDP reply from ${packet.address.hostAddress}: " +
                    "location=${parsed.location} st=${parsed.st ?: "?"}",
            )
        }
    }

    private fun describeRenderer(location: SsdpLocation, http: UpnpHttp): DiscoveredDevice? {
        val uri = runCatching { URI(location.location) }.getOrNull()
        val host = uri?.host?.takeIf { it.isNotBlank() } ?: return null
        val port = uri.port.takeIf { it > 0 } ?: DEFAULT_HTTP_PORT
        return try {
            val answer = http.get(location.location)
            if (answer.status !in HTTP_OK) {
                Diag.log(TAG, "dewidebug SSDP description ${location.location} answered HTTP ${answer.status}; skipped")
                return null
            }
            val parsed = UpnpDevice.parse(answer.body, location.location)
            if (parsed.service(UpnpDevice.AV_TRANSPORT) == null) {
                Diag.log(TAG, "dewidebug SSDP ${location.location} has no AVTransport service; skipped")
                return null
            }
            val name = parsed.friendlyName?.takeIf { it.isNotBlank() } ?: parsed.model ?: host
            val id = "dlna-${location.usn?.takeIf { it.isNotBlank() } ?: "$host:$port"}"
            Diag.log(
                TAG,
                "dewidebug SSDP renderer found: name=\"$name\" host=$host port=$port model=${parsed.model ?: "?"}",
            )
            DiscoveredDevice(
                id = id,
                name = name,
                host = host,
                port = port,
                protocol = DiscoveredProtocol.DLNA,
                model = parsed.model,
                descriptionUrl = location.location,
            )
        } catch (e: IOException) {
            Diag.warn(TAG, "dewidebug SSDP description ${location.location} failed: ${e.message}")
            null
        } catch (e: org.xml.sax.SAXException) {
            Diag.warn(TAG, "dewidebug SSDP description ${location.location} invalid XML: ${e.message}")
            null
        } catch (e: javax.xml.parsers.ParserConfigurationException) {
            Diag.warn(TAG, "dewidebug SSDP description ${location.location} parser config error: ${e.message}")
            null
        } catch (@Suppress("TooGenericExceptionCaught") e: RuntimeException) {
            Diag.warn(TAG, "dewidebug SSDP description ${location.location} unexpected error: ${e.message}")
            null
        }
    }
}
