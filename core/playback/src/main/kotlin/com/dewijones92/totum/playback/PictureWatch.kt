package com.dewijones92.totum.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.PictureStallJudge

@UnstableApi
internal class PictureWatch(
    private val local: () -> ExoPlayer?,
    private val current: () -> Player?,
    private val onStall: (mediaId: String, idleMs: Long, why: String) -> Unit = { _, _, _ -> },
    private val clock: () -> Long = android.os.SystemClock::elapsedRealtime,
) {

    private val handler = Handler(Looper.getMainLooper())
    private var atLastTick: FrameCounts? = null
    private val judge = PictureStallJudge()
    private var judgedMediaId: String? = null
    private var lastKind: PictureStallJudge.Kind? = null
    private var askedAtMs: Long? = null

    private val tick = object : Runnable {
        override fun run() {
            val player = local()
            val now = player?.videoDecoderCounters?.let(FrameCounts::of)
            val showing = player != null && player.isPlaying && current() === player
            if (showing && now != null) {
                val since = atLastTick?.let { now - it } ?: now
                Diag.log("playback", "video frames in the last ${TICK_MS / MILLI}s: ${since.describe()}")
            }
            atLastTick = now
            handler.postDelayed(this, TICK_MS)
        }
    }

    private val sample = object : Runnable {
        override fun run() {
            judgeOnce()
            handler.postDelayed(this, SAMPLE_MS)
        }
    }

    fun start() {
        handler.postDelayed(tick, TICK_MS)
        handler.postDelayed(sample, SAMPLE_MS)
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
    }

    fun handled(stepped: Boolean) {
        askedAtMs = null
        judge.handled(stepped)
        Diag.log(
            "playback",
            "dewidebug picture stall handled: ${if (stepped) "stepped down" else "nothing lower to step to"}",
        )
    }

    private fun judgeOnce() {
        val player = local() ?: return
        val mediaId = player.currentMediaItem?.mediaId
        if (mediaId != judgedMediaId) {
            judgedMediaId = mediaId
            lastKind = null
            askedAtMs = null
            judge.reset()
        }
        val asked = askedAtMs
        if (asked != null && clock() - asked < ANSWER_WAIT_MS) return
        val counts = player.videoDecoderCounters?.let(FrameCounts::of)
        val verdict = judge.judge(
            PictureStallJudge.Sample(
                atMs = clock(),
                playing = player.isPlaying,
                buffering = player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition,
                hasVideo = player.videoFormat != null && counts != null,
                shown = current() === player,
                rendered = counts?.rendered,
                droppedLate = counts?.droppedLate,
                skipped = counts?.skipped,
            ),
        )
        val dropRatio = verdict.dropRatio
        val worthALine = verdict.kind != lastKind || (dropRatio != null && dropRatio >= LOG_DROP_RATIO)
        if (worthALine) {
            lastKind = verdict.kind
            Diag.log(
                "playback",
                "dewidebug picture judge for $mediaId says ${verdict.kind}: ${verdict.why} " +
                    "[dropRatio=${dropRatio?.let { "%.2f".format(it) } ?: "n/a"} " +
                    "limit=${PictureStallJudge.DROPPED_PERCENT_LIMIT}% " +
                    "speed=${player.playbackParameters.speed} skipSilence=${player.skipSilenceEnabled} " +
                    "decoder=${player.videoFormat?.sampleMimeType ?: "none"}]",
            )
        }
        if (verdict.stepDown && mediaId != null) {
            askedAtMs = clock()
            onStall(mediaId, verdict.idleMs, verdict.why)
        }
    }

    fun afterCast() {
        val before = local()?.videoDecoderCounters?.let(FrameCounts::of)
        handler.postDelayed(
            {
                val player = local() ?: return@postDelayed
                val now = player.videoDecoderCounters?.let(FrameCounts::of)
                val since = now?.let { n -> before?.let { n - it } ?: n }
                Diag.log(
                    "cast",
                    "back on the phone ${AFTER_CAST_MS}ms: ${since?.describe() ?: "no video decoder"} " +
                        "(playing=${player.isPlaying}, at ${player.currentPosition}ms)",
                )
            },
            AFTER_CAST_MS,
        )
    }

    private companion object {
        const val TICK_MS = 30_000L
        const val SAMPLE_MS = 2_000L
        const val ANSWER_WAIT_MS = 10_000L
        const val LOG_DROP_RATIO = 0.5
        const val AFTER_CAST_MS = 5_000L
        const val MILLI = 1000
    }
}
