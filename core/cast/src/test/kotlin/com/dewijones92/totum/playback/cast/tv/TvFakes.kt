package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.ScreenReport
import org.junit.Assert.assertTrue
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

internal class FakeMemory : TvMemory {
    private val kept = CopyOnWriteArrayList<PairedPhone>()

    override fun phones(): List<PairedPhone> = kept.toList()

    override fun keep(phone: PairedPhone) {
        kept.removeIf { it.id == phone.id }
        kept += phone
    }

    override fun forgetAll() = kept.clear()
}

internal class FakeTvPlayer : TvPlayer {
    override var onChange: () -> Unit = {}

    @Volatile var state = TvPlayerNow()

    val told = CopyOnWriteArrayList<String>()

    @Volatile var lastLoad: TvLoad? = null

    fun becomes(next: TvPlayerNow) {
        state = next
        onChange()
    }

    override fun load(load: TvLoad) {
        lastLoad = load
        told += "load ${load.load}"
        state = TvPlayerNow(load = load.load, positionMs = load.positionMs, playing = load.play)
    }

    override fun play() {
        told += "play"
        state = state.copy(playing = true)
    }

    override fun pause() {
        told += "pause"
        state = state.copy(playing = false)
    }

    override fun seekTo(positionMs: Long) {
        told += "seek $positionMs"
        state = state.copy(positionMs = positionMs)
    }

    override fun rate(rate: Float) {
        told += "rate $rate"
    }

    override fun volume(percent: Int) {
        told += "volume $percent"
        state = state.copy(volumePercent = percent)
    }

    override fun stop() {
        told += "stop"
        state = TvPlayerNow()
    }

    override fun now(): TvPlayerNow = state
}

internal class FakePhone(val id: String = "phone-1", val name: String = "A test phone") {
    @Volatile var guestKey: String? = null

    val reports = CopyOnWriteArrayList<ScreenReport>()
    val link = ScreenLink(
        key = "the-page-key",
        page = { ByteArray(0) },
        pollWaitMs = 300,
        guest = { given -> TV_ID.takeIf { given == guestKey } },
    ).apply { onReport = { _, report -> reports += report } }
    private val server = CastHttpServer(
        { link.replyTo(it) ?: HttpReply.Bytes(404, "text/plain", ByteArray(0)) },
        InetAddress.getLoopbackAddress(),
    )
    val port: Int = server.start(0)

    fun gone() = server.stop()
}

internal const val TV_ID = "tv-for-tests"

internal fun eventually(what: String, check: () -> Boolean) {
    val until = System.nanoTime() + 10_000_000_000L
    while (System.nanoTime() < until) {
        if (check()) return
        Thread.sleep(10)
    }
    assertTrue(what, check())
}
