package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.playback.cast.HttpDoor
import com.dewijones92.totum.playback.cast.control.Didl
import com.dewijones92.totum.playback.cast.control.UpnpAnswer
import com.dewijones92.totum.playback.cast.control.UpnpDevice
import com.dewijones92.totum.playback.cast.control.UpnpHttp
import com.dewijones92.totum.playback.cast.control.UpnpSoap
import com.dewijones92.totum.playback.cast.tv.FakeMemory
import com.dewijones92.totum.playback.cast.tv.FakeTvPlayer
import com.dewijones92.totum.playback.cast.tv.TV_ID
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFacts
import com.dewijones92.totum.playback.cast.tv.TvPlayerNow
import com.dewijones92.totum.playback.cast.tv.TvReceiver
import com.dewijones92.totum.playback.cast.tv.TvTimings
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

internal class FakeSenders : SenderMemory {
    private val known = CopyOnWriteArrayList<Sender>()

    override val wanted: Boolean get() = true

    override fun allowed(): List<Sender> = known.toList()

    override fun allow(sender: Sender) {
        known += sender
    }

    override fun forget(address: String) {
        known.removeIf { it.address == address }
    }
}

internal class TvAmongOtherApps(vararg allowed: String, door: HttpDoor = Everybody) : AutoCloseable {
    private object Everybody : HttpDoor {
        override fun enter(from: InetAddress): Boolean = true

        override fun left() = Unit
    }

    private val aheadMs = AtomicLong()
    private val clock = { System.nanoTime() / NANOS_PER_MS + aheadMs.get() }
    val senders = FakeSenders().apply { allowed.forEach { allow(Sender(it, "An allowed device")) } }
    val player = FakeTvPlayer().apply { state = TvPlayerNow(volumePercent = 30) }

    private val memory = FakeMemory()

    @Volatile var face: TvFace? = null
        private set

    val receiver = TvReceiver(
        memory = memory,
        facts = { TvFacts(TV_ID, "A test TV", "AVC:1080", 1080) },
        player = player,
        timings = TvTimings(reportMs = 50, retryMs = 50, lostAfterMs = 60_000),
        clock = clock,
        newPin = { PIN },
        senders = senders,
        onFace = { face = it },
    )
    val ownPort = receiver.start(0)
    val renderer = TvRenderer(
        apps = receiver.others,
        tvId = TV_ID,
        name = { "A test TV" },
        clock = clock,
        door = { door },
        searchPort = 0,
        decoders = { setOf("video/avc", "audio/mp4a-latm", "audio/mpeg") },
    )
    val port = renderer.start(0)
    val address get() = "http://127.0.0.1:$port/description.xml"

    fun pairedSecret(): String = memory.phones().single().secret

    fun pairedPhone(): String? = memory.phones().singleOrNull()?.name

    fun later(ms: Long) {
        aheadMs.addAndGet(ms)
        receiver.tick()
    }

    override fun close() {
        renderer.stop()
        receiver.stop()
    }

    companion object {
        const val PIN = "246810"
        private const val NANOS_PER_MS = 1_000_000L
    }
}

internal class HeardAnswer(val status: Int, val headers: Map<String, String>, val body: String)

internal class AnotherDevice(val address: String, private val tv: TvAmongOtherApps) : UpnpHttp {
    override fun get(url: String): UpnpAnswer = exchange(url, "GET", emptyMap(), "")

    override fun post(url: String, headers: Map<String, String>, body: String): UpnpAnswer =
        exchange(url, "POST", headers, body)

    private fun exchange(url: String, method: String, headers: Map<String, String>, body: String): UpnpAnswer {
        val heard = ask(method, URI(url).path, headers, body)
        return UpnpAnswer(heard.status, heard.body)
    }

    fun ask(
        method: String,
        path: String,
        headers: Map<String, String> = emptyMap(),
        body: String = "",
        host: String = "127.0.0.1:${tv.port}",
    ): HeardAnswer {
        val bytes = body.toByteArray()
        val length = if (method == "POST" && "Content-Length" !in headers) {
            mapOf("Content-Length" to "${bytes.size}")
        } else {
            emptyMap()
        }
        val lines = (mapOf("Host" to host, "User-Agent" to "TestCaster/1.0") + length + headers)
            .filterValues { it.isNotEmpty() }
            .map { (name, value) -> "$name: $value" }
        val head = (listOf("$method $path HTTP/1.1") + lines).joinToString("\r\n", postfix = "\r\n\r\n")
        return Socket("127.0.0.1", tv.port, InetAddress.getByName(address), 0).use { socket ->
            socket.soTimeout = PATIENCE_MS
            socket.getOutputStream().apply {
                write(head.toByteArray() + bytes)
                flush()
            }
            heard(socket.getInputStream().readBytes().toString(Charsets.UTF_8))
        }
    }

    private fun heard(text: String): HeardAnswer {
        val lines = text.substringBefore("\r\n\r\n").split("\r\n")
        return HeardAnswer(
            lines.first().split(' ')[1].toInt(),
            lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() },
            text.substringAfter("\r\n\r\n", ""),
        )
    }

    fun call(service: String, action: String, vararg more: Pair<String, String>): Map<String, String> {
        val device = UpnpDevice.parse(get(tv.address).body, tv.address)
        return UpnpSoap(this).call(device.service(service)!!, action, more.asList())
    }

    fun transport(action: String, vararg more: Pair<String, String>): Map<String, String> =
        call(UpnpDevice.AV_TRANSPORT, action, "InstanceID" to "0", *more)

    fun rendering(action: String, vararg more: Pair<String, String>): Map<String, String> =
        call(UpnpDevice.RENDERING_CONTROL, action, "InstanceID" to "0", "Channel" to "Master", *more)

    fun sends(url: String = FILM, title: String = "A test film", mime: String = "video/mp4") {
        val about = Didl.item(title, url, Didl.protocolInfo(mime), Didl.VIDEO)
        transport("SetAVTransportURI", "CurrentURI" to url, "CurrentURIMetaData" to about)
    }

    fun plays(url: String = FILM) {
        sends(url)
        transport("Play", "Speed" to "1")
    }

    val state: String? get() = transport("GetTransportInfo")["CurrentTransportState"]

    companion object {
        const val FILM = "http://203.0.113.7/film.mp4"
        private const val PATIENCE_MS = 10_000
    }
}
