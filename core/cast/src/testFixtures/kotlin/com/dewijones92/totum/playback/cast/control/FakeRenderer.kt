package com.dewijones92.totum.playback.cast.control

import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.HttpDoor
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import java.net.InetAddress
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

/** Runs on a phone too, so a test can go through the real service. */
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

    /** A renderer that is down takes the call and hangs up. */
    private val door = object : HttpDoor {
        override fun enter(from: InetAddress): Boolean = !down
        override fun left() = Unit
    }

    private val server =
        CastHttpServer(::answer, InetAddress.getByName("127.0.0.1"), door = door, mostBody = MOST_BODY)

    public val port: Int = server.start(0)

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

    private fun answer(request: HttpRequest): HttpReply {
        if (request.path == "/description.xml") return reply(200, description())
        val body = request.body?.toString(Charsets.UTF_8).orEmpty()
        val action = request.header("SOAPACTION").orEmpty().trim('"').substringAfter('#')
        val args = UpnpXml.parse(body).documentElement.let { root ->
            UpnpXml.all(root, action).firstOrNull()?.let { element ->
                UpnpXml.children(element).associate { it.localName to it.textContent.orEmpty() }
            }.orEmpty()
        }
        synchronized(calls) { calls += Call(action, args) }
        slow?.takeIf { it.first == action }?.let { Thread.sleep(it.second) }
        if (action in refuse) {
            return reply(
                500,
                "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body><s:Fault><detail>" +
                    "<UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\"><errorCode>701</errorCode>" +
                    "<errorDescription>Transition not available</errorDescription></UPnPError></detail></s:Fault>" +
                    "</s:Body></s:Envelope>",
            )
        }
        val usual = response(action, args)
        return reply(200, answers[action] ?: usual)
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

    private fun reply(status: Int, text: String) =
        HttpReply.Bytes(status, "text/xml", text.toByteArray(Charsets.UTF_8))

    override fun close(): Unit = server.stop()

    private companion object {
        const val MOST_BODY = 64 * 1024
    }
}
