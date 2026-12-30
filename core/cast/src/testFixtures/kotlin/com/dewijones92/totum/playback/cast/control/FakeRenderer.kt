package com.dewijones92.totum.playback.cast.control

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

public fun <T> runSuspend(block: suspend () -> T): T {
    var result: Result<T>? = null
    block.startCoroutine(
        Continuation(EmptyCoroutineContext) { result = it },
    )
    return checkNotNull(result) { "suspend block did not complete synchronously" }.getOrThrow()
}

public class FakeRenderer(
    private val sink: String = "http-get:*:application/x-mpegURL:*,http-get:*:audio/mpeg:*",
    private val withVolume: Boolean = true,
) : AutoCloseable {

    public class Call(public val action: String, public val args: Map<String, String>)

    public val calls: MutableList<Call> = mutableListOf()

    @Volatile public var transportState: String = "STOPPED"

    @Volatile public var transportStatus: String = "OK"

    @Volatile public var relTime: String = "0:00:00"

    @Volatile public var trackDuration: String = "0:00:00"

    @Volatile public var volume: Int = 30

    @Volatile public var refuse: Set<String> = emptySet()

    @Volatile public var answers: Map<String, String> = emptyMap()

    @Volatile public var down: Boolean = false

    @Volatile public var slow: Pair<String, Long>? = null

    /** How long it goes on letting go of what plays. It answers a Stop at once, as real ones do. */
    @Volatile public var letsGoMs: Long = 0

    /** Whether what it was given last came after that. If not it plays without a picture, and never says so. */
    @Volatile public var hasTheScreen: Boolean = false
        private set

    @Volatile private var goneAt: Long = 0

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange -> answer(exchange) }
        executor = Executors.newCachedThreadPool { work -> Thread(work).apply { isDaemon = true } }
        start()
    }

    public val port: Int get() = server.address.port

    public val descriptionUrl: String get() = "http://127.0.0.1:$port/description.xml"

    public fun actions(): List<String> = synchronized(calls) { calls.map { it.action } }

    public fun last(action: String): Call = synchronized(calls) { calls.last { it.action == action } }

    public fun count(action: String): Int = synchronized(calls) { calls.count { it.action == action } }

    private fun description(): String {
        val rendering = if (withVolume) {
            "<service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>" +
                "<controlURL>/rc/control</controlURL></service>"
        } else {
            ""
        }
        return """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device>
            <friendlyName>Fake renderer</friendlyName><modelName>Fake</modelName><serviceList>
            <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/av/control</controlURL></service>
            <service><serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType><controlURL>/cm/control</controlURL></service>
            $rendering
            </serviceList></device></root>"""
    }

    private fun answer(exchange: HttpExchange) {
        if (down) {
            exchange.close()
            return
        }
        val path = exchange.requestURI.path
        if (path == "/description.xml") {
            reply(exchange, 200, description())
            return
        }
        val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
        val action = exchange.requestHeaders.getFirst("SOAPACTION").orEmpty().trim('"').substringAfter('#')
        val args = UpnpXml.parse(body).documentElement.let { root ->
            UpnpXml.all(root, action).firstOrNull()?.let { element ->
                UpnpXml.children(element).associate { it.localName to it.textContent.orEmpty() }
            }.orEmpty()
        }
        synchronized(calls) { calls += Call(action, args) }
        slow?.takeIf { it.first == action }?.let { Thread.sleep(it.second) }
        if (action in refuse) {
            reply(
                exchange,
                500,
                "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body><s:Fault><detail>" +
                    "<UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\"><errorCode>701</errorCode>" +
                    "<errorDescription>Transition not available</errorDescription></UPnPError></detail></s:Fault>" +
                    "</s:Body></s:Envelope>",
            )
            return
        }
        val usual = response(action, args)
        reply(exchange, 200, answers[action] ?: usual)
    }

    private fun response(action: String, args: Map<String, String>): String {
        val out = when (action) {
            "GetProtocolInfo" -> mapOf("Source" to "", "Sink" to sink)
            "GetTransportInfo" -> mapOf(
                "CurrentTransportState" to if (isLettingGo()) "PLAYING" else transportState,
                "CurrentTransportStatus" to transportStatus,
                "CurrentSpeed" to "1",
            )
            "GetPositionInfo" -> mapOf("RelTime" to relTime, "TrackDuration" to trackDuration)
            "GetVolume" -> mapOf("CurrentVolume" to volume.toString())
            "SetVolume" -> {
                volume = args.getValue("DesiredVolume").toInt()
                emptyMap()
            }
            "Play" -> {
                transportState = "PLAYING"
                emptyMap()
            }
            "Pause" -> {
                transportState = "PAUSED_PLAYBACK"
                emptyMap()
            }
            "Stop" -> {
                if (transportState == "PLAYING") goneAt = System.currentTimeMillis() + letsGoMs
                transportState = "STOPPED"
                emptyMap()
            }
            "SetAVTransportURI" -> {
                hasTheScreen = !isLettingGo()
                emptyMap()
            }
            "Seek" -> {
                relTime = args.getValue("Target")
                emptyMap()
            }
            else -> emptyMap()
        }
        return "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>" +
            "<u:${action}Response xmlns:u=\"urn:schemas-upnp-org:service:X:1\">" +
            out.entries.joinToString("") { "<${it.key}>${UpnpXml.escape(it.value)}</${it.key}>" } +
            "</u:${action}Response></s:Body></s:Envelope>"
    }

    private fun isLettingGo(): Boolean = System.currentTimeMillis() < goneAt

    private fun reply(exchange: HttpExchange, status: Int, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "text/xml")
        exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    override fun close(): Unit = server.stop(0)
}
