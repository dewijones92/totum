package com.dewijones92.totum.playback.cast

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.HandlerTicker
import com.dewijones92.totum.playback.Ticker

@UnstableApi
@Suppress("TooManyFunctions")
internal class TimeMappedCastPlayer(
    private val cast: Player,
    private val timelineFor: (String) -> CastTimeline?,
    private val ticker: Ticker = HandlerTicker(),
) : ForwardingPlayer(cast) {

    private var nudged: String? = null

    /** The times of the item before a link that broke: the stream's own are gone when it is back. */
    private var known: Pair<String, CastTimeline>? = null

    /** Asked when it is told to play. True when that was seen to in another way. */
    var beforeItPlays: () -> Boolean = { false }

    private val endWatch = object : Runnable {
        override fun run() {
            nudgeAtTheRealEnd()
            if (cast.isPlaying) ticker.later(this, WATCH_MS)
        }
    }

    private val watchWhilePlaying = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            ticker.cancel(endWatch)
            if (isPlaying) ticker.later(endWatch, WATCH_MS)
        }
    }

    init {
        cast.addListener(watchWhilePlaying)
        if (cast.isPlaying) ticker.later(endWatch, WATCH_MS)
    }

    private fun timeline(): CastTimeline? {
        val id = cast.currentMediaItem?.mediaId ?: return null
        return timelineFor(id)?.also { known = id to it }?.takeIf { it.cutsSilences }
    }

    /**
     * Where the TV [has] the item that only waits [here] since the link to it broke, or null when it has another one.
     * The TV may have played on, so its place is the true one. What is played here meanwhile was heard here.
     */
    fun placeOf(has: OnTheTv?, here: Player?): Long? {
        val waits = here?.takeUnless { it.playWhenReady }?.currentMediaItem?.mediaId
        if (has == null || waits == null || waits != has.itemId) return null
        val times = timelineFor(waits) ?: known?.takeIf { it.first == waits }?.second
        return times?.takeIf { it.cutsSilences }?.sourceFor(has.atMs * MICROS_PER_MS)?.div(MICROS_PER_MS) ?: has.atMs
    }

    private fun toSourceMs(tvMs: Long): Long =
        timeline()?.sourceFor(tvMs * MICROS_PER_MS)?.div(MICROS_PER_MS) ?: tvMs

    private fun toTvMs(sourceMs: Long): Long =
        timeline()?.tvFor(sourceMs * MICROS_PER_MS)?.div(MICROS_PER_MS) ?: sourceMs

    private fun sourceDurationMs(): Long? =
        timeline()?.sourceDurationMicros()?.takeIf { it > 0 }?.div(MICROS_PER_MS)

    override fun getDuration(): Long = sourceDurationMs() ?: super.getDuration()

    override fun getContentDuration(): Long = sourceDurationMs() ?: super.getContentDuration()

    override fun getCurrentPosition(): Long = toSourceMs(super.getCurrentPosition())

    override fun getContentPosition(): Long = toSourceMs(super.getContentPosition())

    override fun getBufferedPosition(): Long = toSourceMs(super.getBufferedPosition())

    override fun getContentBufferedPosition(): Long = toSourceMs(super.getContentBufferedPosition())

    override fun seekTo(positionMs: Long) {
        val tv = toTvMs(positionMs)
        if (tv != positionMs) Diag.log("cast", "seek to ${positionMs}ms of the source is ${tv}ms on the TV")
        super.seekTo(tv)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        super.seekTo(
            mediaItemIndex,
            if (mediaItemIndex == cast.currentMediaItemIndex) toTvMs(positionMs) else positionMs
        )
    }

    override fun play() {
        if (!beforeItPlays()) super.play()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (!playWhenReady || !beforeItPlays()) super.setPlayWhenReady(playWhenReady)
    }

    private fun nudgeAtTheRealEnd() {
        val id = cast.currentMediaItem?.mediaId ?: return
        val end = timeline()?.endTvUs ?: return
        val tvMs = super.getCurrentPosition()
        if (!cast.isPlaying) return
        if (tvMs * MICROS_PER_MS < end - SLACK_US) {
            nudged = null
            return
        }
        if (nudged == id) return
        nudged = id
        val next = cast.hasNextMediaItem()
        Diag.log(
            "cast",
            "$id: the cut audio ends at ${end / MICROS_PER_MS}ms on the TV (at ${tvMs}ms now); " +
                if (next) "moving the TV to the next queued item" else "stopping the TV so the queue moves on",
        )
        if (next) super.seekToNextMediaItem() else super.stop()
    }

    fun stopWatching() {
        cast.removeListener(watchWhilePlaying)
        ticker.cancel(endWatch)
    }

    private companion object {
        const val WATCH_MS = 500L
        const val SLACK_US = 300_000L
        const val MICROS_PER_MS = 1000L
    }
}
