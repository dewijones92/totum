package com.dewijones92.totum.playback.cast.control

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.playback.cast.RoutedStream
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.ScreenListeners
import com.dewijones92.totum.playback.cast.ScreenLoad
import com.dewijones92.totum.playback.cast.ScreenReport
import com.dewijones92.totum.playback.cast.StaleReports
import com.dewijones92.totum.playback.cast.loadCommand
import com.dewijones92.totum.playback.cast.reportIsCurrent
import com.dewijones92.totum.playback.cast.screenProfile
import com.dewijones92.totum.playback.cast.showPictureCommand

@Suppress("TooManyFunctions")
public class ScreenControl(
    private val screenId: String,
    private val link: ScreenLink,
    private val listeners: ScreenListeners,
    private val tag: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val wordsFor: (error: String) -> WhyItFailed? = { null },
) : CastControl {

    private val stale = StaleReports(clock)
    private var loads = 0L
    private var endedFor = NONE
    private var rate = 1f
    private var wanted: Wanted? = null
    private var plays = true

    @Volatile private var latest: CastReading? = null

    @Volatile private var volume: Int? = null

    @Volatile override var whyFailed: WhyItFailed? = null
        private set

    @Volatile private var volumeSetAt = NONE

    override var onEnded: (failed: Boolean) -> Unit = {}
    override var onLost: (reason: String) -> Unit = {}
    override var onPlaysNow: (playing: Boolean) -> Unit = {}

    override val screen: CastScreen? get() = screenProfile(link.screen(screenId))

    override val keepsAddressesPrivate: Boolean get() = true

    override val showsStills: Boolean get() = true

    @Volatile override var startsPaused: Boolean = false

    private class Wanted(val url: String, val title: String, val startAtMs: Long)

    public fun listening(): ScreenControl = apply {
        listeners.listen(screenId, ::reported, ::seekedOnThePage) { reason -> onLost(reason) }
    }

    @Synchronized
    override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) {
        loads++
        stale.current()
        latest = null
        whyFailed = null
        if (contentType.startsWith("image/")) {
            wanted = null
            Diag.log(tag, "$screenId: load $loads of the photo \"$title\" ($contentType), shown from its own address")
            link.send(screenId, showPictureCommand(url, title, direct = true))
            return
        }
        wanted = Wanted(url, title, startAtMs)
        plays = !startsPaused
        Diag.log(tag, "$screenId: load $loads of \"$title\" from ${startAtMs}ms ($contentType) plays=$plays")
        sendLoad()
    }

    private fun sendLoad() {
        val now = wanted ?: return
        link.send(
            screenId,
            loadCommand(
                ScreenLoad(loads, RoutedStream(now.url, direct = false), now.startAtMs, plays, rate, now.title, null)
            ),
        )
    }

    @Synchronized
    override fun pause(paused: Boolean) {
        plays = !paused
        link.send(screenId, if (paused) """{"do":"pause"}""" else """{"do":"play"}""")
    }

    override fun seek(positionMs: Long) {
        latest = latest?.movedTo(positionMs, clock())
        link.send(screenId, """{"do":"seek","pos":$positionMs}""")
    }

    @Synchronized
    override fun rate(rate: Float) {
        if (this.rate == rate) return
        this.rate = rate
        link.send(screenId, """{"do":"rate","rate":$rate}""")
    }

    override fun volume(percent: Int) {
        volume = percent
        volumeSetAt = clock()
        Diag.log(tag, "$screenId: volume $percent%")
        link.send(screenId, """{"do":"volume","level":${percent / PERCENT}}""")
    }

    override fun volumePercent(): Int? = volume

    @Synchronized
    override fun stop() {
        wanted = null
        latest = null
        link.send(screenId, """{"do":"stop"}""")
    }

    override fun release(): Unit = stop()

    override fun reading(): CastReading? = latest

    override suspend fun reachable(): Boolean {
        val heard = link.heardWithin(screenId, HEARD_WITHIN_MS)
        if (!heard) Diag.warn(tag, "$screenId: not heard from in the last few seconds, so not reachable")
        return heard
    }

    @Synchronized
    private fun reported(report: ScreenReport) {
        noteVolume(report)
        if (loads == 0L && report.load == 0L) return
        if (!reportIsCurrent(report.load, loads)) {
            val verdict = stale.stale(report.load, loads)
            verdict.lines.forEach { Diag.log(tag, "$screenId: $it") }
            if (verdict.resend) sendLoad()
            return
        }
        stale.current()
        report.error?.let { Diag.warn(tag, "$screenId reports an error: $it") }
        val before = latest?.playsNow
        val now = CastReading(
            report.positionMs,
            null,
            playing = report.playing && !report.buffering,
            atMs = report.atMs,
            paused = !report.playing && !report.ended && report.error == null,
            rate = rate,
            buffering = report.playing && report.buffering,
        )
        latest = now
        now.playsNow?.takeIf { it != before }?.let(onPlaysNow)
        if (report.ended && endedFor != loads) {
            endedFor = loads
            Diag.log(tag, "$screenId: load $loads reached its end at ${report.positionMs}ms")
            onEnded(false)
        }
        report.error?.let(::failed)
    }

    private fun failed(error: String) {
        if (endedFor == loads) return
        val why = wordsFor(error) ?: return
        endedFor = loads
        whyFailed = why
        Diag.warn(tag, "dewidebug $screenId: load $loads cannot be played there: ${why.inFull}")
        onEnded(true)
    }

    private fun noteVolume(report: ScreenReport) {
        val said = report.volumePercent ?: return
        val setAt = volumeSetAt
        if (setAt != NONE && clock() - setAt < VOLUME_SETTLE_MS) return
        if (said != volume) Diag.log(tag, "$screenId: the page's own volume is $said% (was ${volume ?: "not known"})")
        volume = said
    }

    private fun seekedOnThePage(positionMs: Long) {
        Diag.log(tag, "$screenId: the page's seek bar asks for ${positionMs}ms")
        seek(positionMs)
    }

    private companion object {
        const val NONE = -1L
        const val PERCENT = 100.0
        const val VOLUME_SETTLE_MS = 2_500L
        const val HEARD_WITHIN_MS = 10_000L
    }
}
