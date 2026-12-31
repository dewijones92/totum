package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import com.dewijones92.totum.playback.cast.RoutedStream
import com.dewijones92.totum.playback.cast.ScreenHost
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.ScreenLoad
import com.dewijones92.totum.playback.cast.ScreenReport
import com.dewijones92.totum.playback.cast.loadCommand
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

/** The home server as a TV meets it: the gate, which knows one token, and the calls behind it. */
internal class PretendHome : AutoCloseable {
    @Volatile var token = "a-token-made-for-this-test"

    @Volatile var answersNothing = false

    val asked = CopyOnWriteArrayList<HttpRequest>()
    val reports = CopyOnWriteArrayList<ScreenReport>()

    @Volatile private var link = newLink()

    private val server = CastHttpServer(::reply, InetAddress.getByName("127.0.0.1"), mostBody = 64 * 1024)
    val address = "http://127.0.0.1:${server.start(0)}"
    val key: HomeKey get() = HomeKey.of(address, token)!!
    val last: ScreenReport? get() = reports.lastOrNull()
    val tab: String? get() = link.screen(TV_ID)?.tab
    val isHere: Boolean get() = link.screen(TV_ID)?.byeAtMs == 0L
    val saidGoodbye: Boolean get() = link.screen(TV_ID)?.let { it.byeAtMs != 0L } == true

    private fun newLink() = ScreenLink(null, { ByteArray(0) }, pollWaitMs = POLL_MS, host = ScreenHost.PI)
        .apply {
            onReport = { _, report -> reports += report }
            onCommand = { _, _ -> }
        }

    fun startsAgain() {
        link = newLink()
    }

    private fun reply(request: HttpRequest): HttpReply {
        asked += request
        val call = request.path.removePrefix("$DOOR/screen/")
        return when {
            answersNothing -> refusal(Http.UNAVAILABLE)
            request.header(HomeServerAuth.HEADER) != token -> refusal(Http.UNAUTHORIZED)
            request.method != "POST" || call == request.path -> refusal(Http.FORBIDDEN)
            else -> link.replyToGuest(TV_ID, call, String(request.body ?: ByteArray(0)), request.from)
        }
    }

    private fun refusal(status: Int) = HttpReply.Bytes(status, "text/plain", ByteArray(0))

    fun send(command: String) = link.send(TV_ID, command)

    fun plays(number: Long, positionMs: Long = 0L, title: String = "A song from home") {
        val stream = RoutedStream("/c/home/$number.mpd", direct = false)
        send(loadCommand(ScreenLoad(number, stream, positionMs, true, 1f, title, null)))
    }

    override fun close() = server.stop()

    companion object {
        const val DOOR = "/fetch/tv/$TV_ID"
        private const val POLL_MS = 300L
    }
}

internal class PretendOldTv : AutoCloseable {
    private val about = """{"id":"$TV_ID","name":"A test TV","version":1,"oldest":1}"""
    private val server = CastHttpServer(
        { HttpReply.Bytes(Http.OK, "application/json", about.toByteArray()) },
        InetAddress.getByName("127.0.0.1"),
    )
    val port = server.start(0)

    override fun close() = server.stop()
}
