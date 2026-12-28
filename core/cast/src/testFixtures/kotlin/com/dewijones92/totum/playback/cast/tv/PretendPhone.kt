package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.RoutedStream
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.ScreenLoad
import com.dewijones92.totum.playback.cast.ScreenQueue
import com.dewijones92.totum.playback.cast.ScreenQueuePage
import com.dewijones92.totum.playback.cast.ScreenReport
import com.dewijones92.totum.playback.cast.loadCommand
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

public class PretendPhone(
    public val id: String,
    public val name: String,
    private val tvId: () -> String,
    private val streams: Map<String, () -> ByteArray> = emptyMap(),
    private val sendsOn: Map<String, String> = emptyMap(),
) {
    @Volatile public var guestKey: String? = null

    @Volatile public var nextIsComing: Boolean = false

    public val reports: CopyOnWriteArrayList<ScreenReport> = CopyOnWriteArrayList()

    public val link: ScreenLink = ScreenLink(
        key = "the-page-key",
        page = { ByteArray(0) },
        pollWaitMs = POLL_MS,
        queue = { ComingOnly { nextIsComing } },
        guest = { given -> tvId().takeIf { given == guestKey } },
    ).apply { onReport = { _, report -> reports += report } }

    private val server = CastHttpServer({ link.replyTo(it) ?: stream(it.path) }, InetAddress.getByName("127.0.0.1"))

    public val port: Int = server.start(0)

    public val last: ScreenReport? get() = reports.lastOrNull()

    private fun stream(path: String): HttpReply {
        sendsOn[path]?.let { return HttpReply.Bytes(FOUND, "text/plain", ByteArray(0), mapOf("Location" to it)) }
        val bytes = streams[path]?.invoke() ?: return HttpReply.Bytes(Http.NOT_FOUND, "text/plain", ByteArray(0))
        return HttpReply.Bytes(Http.OK, "application/octet-stream", bytes)
    }

    public fun connect(calls: TvCalls, secret: String) {
        val before = link.screen(tvId())?.tab
        check(calls.invite(id, secret, port) { guestKey = it } == TvAnswer.Yes(Unit)) { "the TV did not come" }
        eventually("the TV says hello") { link.screen(tvId())?.tab.let { it != null && it != before } }
    }

    public fun send(command: String): Long = link.send(tvId(), command)

    public fun load(
        number: Long,
        path: String,
        positionMs: Long = 0L,
        title: String = "A song",
        direct: Boolean = false,
        play: Boolean = true,
        anyway: Boolean = false,
    ) {
        val stream = RoutedStream("http://203.0.113.9:1234$path", direct)
        send(loadCommand(ScreenLoad(number, stream, positionMs, play, 1f, title, null, anyway)))
    }

    public fun gone(): Unit = server.stop()

    private companion object {
        const val POLL_MS = 300L
        const val FOUND = 302
    }
}

private class ComingOnly(private val coming: () -> Boolean) : ScreenQueue {
    override fun version(): Long = 1L

    override fun page(from: Int?, count: Int): ScreenQueuePage = ScreenQueuePage(1L, 0, null, 0, emptyList())

    override fun play(position: Int, key: String): String? = null

    override fun startCurrent(): String? = null

    override fun nextIsComing(): Boolean = coming()
}

public fun eventually(what: String, withinMs: Long = 10_000L, check: () -> Boolean) {
    val until = System.nanoTime() + withinMs * NANOS_PER_MS
    while (!check()) {
        if (System.nanoTime() > until) throw AssertionError("not within ${withinMs}ms: $what")
        Thread.sleep(LOOK_AGAIN_MS)
    }
}

private const val NANOS_PER_MS = 1_000_000L
private const val LOOK_AGAIN_MS = 10L
