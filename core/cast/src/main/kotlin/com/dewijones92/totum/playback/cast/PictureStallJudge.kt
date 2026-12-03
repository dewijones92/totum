package com.dewijones92.totum.playback.cast

import kotlin.math.roundToInt

public class PictureStallJudge(private val windowMs: Long = WINDOW_MS) {

    public data class Sample(
        val atMs: Long,
        val playing: Boolean,
        val buffering: Boolean,
        val positionMs: Long?,
        val hasVideo: Boolean = true,
        val shown: Boolean = true,
        val rendered: Int? = null,
        val droppedLate: Int? = null,
        val skipped: Int? = null,
    )

    public enum class Kind {
        NOT_WATCHING,
        NOT_PLAYING,
        BUFFERING,
        MOVING,
        WAITING,
        NOTHING_TO_DRAW,
        GAVE_UP,
        STEP_DOWN,
    }

    public class Verdict(
        public val kind: Kind,
        public val idleMs: Long,
        public val why: String,
        public val dropRatio: Double? = null,
    ) {
        public val stepDown: Boolean get() = kind == Kind.STEP_DOWN
    }

    private class DropWindow(
        val elapsedMs: Long,
        val renderedIn: Int,
        val droppedIn: Int,
        val skippedIn: Int?,
    ) {
        val frames: Int get() = renderedIn + droppedIn
        val ratio: Double get() = droppedIn.toDouble() / frames
        val percent: Int get() = (ratio * PERCENT).roundToInt()
        val tooMany: Boolean get() = droppedIn.toLong() * PERCENT > frames.toLong() * DROPPED_PERCENT_LIMIT
        val summary: String
            get() = "dropped=$droppedIn rendered=$renderedIn of $frames frames in ${elapsedMs}ms, " +
                "skipped=${skippedIn ?: "n/a"} (skipped frames are not counted as drops)"
    }

    private var baselined = false
    private var gaveUp = false
    private var gaveUpOnDrops = false
    private var lastStepWasDrops = false
    private var progressAtMs = 0L
    private var lastRendered: Int? = null
    private var lastPositionMs: Long? = null
    private var droppedAtProgress: Int? = null
    private var windowAtMs = 0L
    private var windowRendered = 0
    private var windowDropped = 0
    private var windowSkipped = 0

    public fun judge(sample: Sample): Verdict {
        val blocked = blockedBy(sample)
        if (blocked != null) {
            baselined = false
            return Verdict(blocked.first, 0L, blocked.second)
        }
        if (!baselined) {
            baseline(sample)
            return Verdict(Kind.WAITING, 0L, "⏳ watching from here (${describe(sample)})")
        }
        return if (sample.rendered != null) judgeRenderer(sample) else judgePosition(sample)
    }

    public fun handled(stepped: Boolean) {
        if (stepped) {
            baselined = false
            gaveUp = false
            gaveUpOnDrops = false
        } else {
            gaveUp = true
            gaveUpOnDrops = lastStepWasDrops
        }
    }

    public fun reset() {
        baselined = false
        gaveUp = false
        gaveUpOnDrops = false
    }

    private fun blockedBy(sample: Sample): Pair<Kind, String>? = when {
        !sample.hasVideo || !sample.shown ->
            Kind.NOT_WATCHING to "no picture is being watched (hasVideo=${sample.hasVideo} shown=${sample.shown})"
        sample.buffering -> Kind.BUFFERING to "buffering, so nothing is expected to draw"
        !sample.playing -> Kind.NOT_PLAYING to "not playing, so nothing is expected to draw"
        else -> null
    }

    private fun baseline(sample: Sample) {
        baselined = true
        progressAtMs = sample.atMs
        lastRendered = sample.rendered
        lastPositionMs = sample.positionMs
        droppedAtProgress = sample.droppedLate
        startDropWindow(sample)
    }

    private fun startDropWindow(sample: Sample) {
        windowAtMs = sample.atMs
        windowRendered = sample.rendered ?: 0
        windowDropped = sample.droppedLate ?: 0
        windowSkipped = sample.skipped ?: 0
    }

    private fun endedDropWindow(sample: Sample): DropWindow? {
        val rendered = sample.rendered ?: return null
        val dropped = sample.droppedLate ?: return null
        val elapsed = sample.atMs - windowAtMs
        if (elapsed < windowMs) return null
        val window = DropWindow(
            elapsedMs = elapsed,
            renderedIn = rendered - windowRendered,
            droppedIn = dropped - windowDropped,
            skippedIn = sample.skipped?.let { it - windowSkipped },
        )
        startDropWindow(sample)
        val newDecoder = window.renderedIn < 0 || window.droppedIn < 0
        return window.takeUnless { newDecoder || it.frames < MIN_WINDOW_FRAMES }
    }

    private fun judgeRenderer(sample: Sample): Verdict {
        val window = endedDropWindow(sample)
        val frames = judgeFrames(sample)
        if (window == null) return frames
        val verdict = when {
            frames.kind == Kind.STEP_DOWN -> frames.also { lastStepWasDrops = false }
            frames.kind == Kind.GAVE_UP -> frames
            !window.tooMany -> frames.also { gaveUpOnDrops = false }
            gaveUpOnDrops -> Verdict(
                Kind.GAVE_UP,
                window.elapsedMs,
                "already at the lowest rung and the decoder still drops ${window.percent}% (${window.summary})",
            )
            else -> {
                lastStepWasDrops = true
                Verdict(
                    Kind.STEP_DOWN,
                    window.elapsedMs,
                    "frames draw but the decoder drops ${window.percent}% of them while sound plays " +
                        "(${window.summary})",
                )
            }
        }
        return Verdict(verdict.kind, verdict.idleMs, verdict.why, window.ratio)
    }

    private fun judgeFrames(sample: Sample): Verdict {
        val rendered = sample.rendered ?: 0
        if (rendered != lastRendered) {
            val why = "picture moving (rendered $lastRendered -> $rendered)"
            moved(sample)
            return Verdict(Kind.MOVING, 0L, why)
        }
        val idle = sample.atMs - progressAtMs
        val droppedSince = sample.droppedLate?.let { it - (droppedAtProgress ?: it) }
        val summary = "rendered=$rendered droppedSinceLastFrame=${droppedSince ?: "unknown"} idle=${idle}ms"
        return when {
            gaveUp -> Verdict(Kind.GAVE_UP, idle, "already at the lowest rung and still not drawing ($summary)")
            idle < windowMs -> Verdict(Kind.WAITING, idle, "no frame yet, window ${windowMs}ms ($summary)")
            droppedSince != null && droppedSince <= 0 ->
                Verdict(Kind.NOTHING_TO_DRAW, idle, "no frames and none dropped either, so nothing to draw ($summary)")
            else -> Verdict(Kind.STEP_DOWN, idle, "sound plays but no frame drawn while the decoder drops ($summary)")
        }
    }

    private fun judgePosition(sample: Sample): Verdict {
        val position = sample.positionMs
        if (position == null || position != lastPositionMs) {
            val why = "position moving (${lastPositionMs ?: "unreadable"} -> ${position ?: "unreadable"})"
            moved(sample)
            return Verdict(Kind.MOVING, 0L, why)
        }
        val idle = sample.atMs - progressAtMs
        val summary = "positionMs=$position idle=${idle}ms"
        return when {
            gaveUp -> Verdict(Kind.GAVE_UP, idle, "already at the lowest rung and still frozen ($summary)")
            idle < windowMs -> Verdict(Kind.WAITING, idle, "position unchanged, window ${windowMs}ms ($summary)")
            else -> Verdict(Kind.STEP_DOWN, idle, "target says playing but the position is frozen ($summary)")
        }
    }

    private fun moved(sample: Sample) {
        progressAtMs = sample.atMs
        lastRendered = sample.rendered
        lastPositionMs = sample.positionMs
        droppedAtProgress = sample.droppedLate
        gaveUp = false
    }

    private fun describe(sample: Sample): String =
        "rendered=${sample.rendered ?: "n/a"} droppedLate=${sample.droppedLate ?: "n/a"} " +
            "positionMs=${sample.positionMs ?: "n/a"}"

    public companion object {
        public const val WINDOW_MS: Long = 10_000L
        public const val DROPPED_PERCENT_LIMIT: Int = 85
        public const val MIN_WINDOW_FRAMES: Int = 20
        private const val PERCENT = 100
    }
}
