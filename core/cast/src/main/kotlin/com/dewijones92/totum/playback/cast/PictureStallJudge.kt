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
        val onScreen: Boolean = true,
        val rendered: Int? = null,
        val droppedLate: Int? = null,
        val skipped: Int? = null,
        val aheadMs: Long? = null,
    )

    public enum class Kind {
        NOT_WATCHING,
        NOT_PLAYING,
        BUFFERING,
        STARTING,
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
        public val windowNote: String? = null,
        public val decoder: Boolean = false,
    ) {
        public val stepDown: Boolean get() = kind == Kind.STEP_DOWN
    }

    private class Pause(val startedAtMs: Long, val rendered: Int?, val droppedLate: Int?, val skipped: Int?)

    private class Loading(val atMs: Long, val fromMs: Long) {
        fun waitingVerdict(nowMs: Long, position: Long?): Verdict? {
            val waitedMs = nowMs - atMs
            if (position != fromMs || waitedMs >= START_TIMEOUT_MS) return null
            return Verdict(
                Kind.STARTING,
                waitedMs,
                "⏳ starting: loaded from ${fromMs}ms ${waitedMs}ms ago and the position has not moved off " +
                    "it yet, so it is a load and not a stall (start timeout ${START_TIMEOUT_MS}ms)",
            )
        }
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
    private var pause: Pause? = null
    private var pausedInWindowMs = 0L
    private var loading: Loading? = null

    @Volatile
    private var startingShown = false

    public val isStarting: Boolean get() = startingShown

    public fun loaded(atMs: Long, fromMs: Long?) {
        reset()
        loading = fromMs?.let { Loading(atMs, it) }
    }

    public fun judge(sample: Sample): Verdict {
        startingShown = false
        val blocked = blockedBy(sample)
        if (blocked != null) return blockedVerdict(sample, blocked.first, blocked.second)
        val resumeNote = resumeFromPause(sample)
        if (!baselined) {
            baseline(sample)
            return Verdict(
                Kind.WAITING,
                0L,
                "⏳ watching from here (${describe(sample)})",
                windowNote = resumeNote,
            )
        }
        val verdict = if (sample.rendered != null) judgeRenderer(sample) else judgePosition(sample)
        return verdict.noted(resumeNote)
    }

    public fun handled(stepped: Boolean) {
        if (stepped) {
            clearWindow()
            gaveUp = false
            gaveUpOnDrops = false
        } else {
            gaveUp = true
            gaveUpOnDrops = lastStepWasDrops
        }
    }

    public fun reset() {
        clearWindow()
        gaveUp = false
        gaveUpOnDrops = false
        loading = null
        startingShown = false
    }

    private fun clearWindow() {
        baselined = false
        pause = null
    }

    private fun blockedVerdict(sample: Sample, kind: Kind, why: String): Verdict {
        if (!baselined) return Verdict(kind, 0L, why)
        if (kind != Kind.BUFFERING) {
            clearWindow()
            return Verdict(kind, 0L, why, windowNote = "window reset: $why")
        }
        if (!gaveUp && !gaveUpOnDrops) {
            starvedDecoder(sample)?.let {
                lastStepWasDrops = true
                return it
            }
        }
        val started = pause
        if (started == null) {
            pause = Pause(sample.atMs, sample.rendered, sample.droppedLate, sample.skipped)
            return Verdict(
                kind,
                0L,
                why,
                windowNote = "window paused: buffering began after ${sample.atMs - windowAtMs}ms of the " +
                    "${windowMs}ms window (cap ${BUFFERING_RESET_MS}ms)",
            )
        }
        val bufferedMs = sample.atMs - started.startedAtMs
        if (bufferedMs <= BUFFERING_RESET_MS) return Verdict(kind, 0L, why)
        clearWindow()
        return Verdict(kind, 0L, why, windowNote = capNote(bufferedMs))
    }

    private fun resumeFromPause(sample: Sample): String? {
        val paused = pause ?: return null
        pause = null
        val pausedMs = sample.atMs - paused.startedAtMs
        if (pausedMs > BUFFERING_RESET_MS) {
            clearWindow()
            return capNote(pausedMs)
        }
        val rendered = countedSince(sample.rendered, paused.rendered)
        val dropped = countedSince(sample.droppedLate, paused.droppedLate)
        if (rendered < 0 || dropped < 0) {
            clearWindow()
            return "window reset: the decoder was replaced while buffering (its counters went backwards)"
        }
        val skipped = countedSince(sample.skipped, paused.skipped).coerceAtLeast(0)
        progressAtMs += pausedMs
        windowAtMs += pausedMs
        windowRendered += rendered
        windowDropped += dropped
        windowSkipped += skipped
        lastRendered = lastRendered?.plus(rendered)
        droppedAtProgress = droppedAtProgress?.plus(dropped)
        pausedInWindowMs += pausedMs
        return "window resumed after ${pausedMs}ms of buffering, ${pausedInWindowMs}ms paused in this window so far " +
            "(ignored while buffering: rendered=$rendered droppedLate=$dropped skipped=$skipped)"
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
        pausedInWindowMs = 0L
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
                    decoder = true,
                )
            }
        }
        return Verdict(verdict.kind, verdict.idleMs, verdict.why, window.ratio, decoder = verdict.decoder)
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
            else -> Verdict(
                Kind.STEP_DOWN,
                idle,
                "sound plays but no frame drawn while the decoder drops ($summary)",
                decoder = true,
            )
        }
    }

    private fun judgePosition(sample: Sample): Verdict {
        val position = sample.positionMs
        val started = loading
        val waiting = started?.waitingVerdict(sample.atMs, position)
        startingShown = waiting != null
        if (started != null && waiting == null) loading = null
        if (waiting != null) return waiting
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

    public companion object {
        public const val WINDOW_MS: Long = 10_000L
        public const val BUFFERING_RESET_MS: Long = 15_000L
        public const val START_TIMEOUT_MS: Long = 45_000L
        public const val DROPPED_PERCENT_LIMIT: Int = 85
        public const val MIN_WINDOW_FRAMES: Int = 20
        private const val PERCENT = 100
    }
}

private fun blockedBy(sample: PictureStallJudge.Sample): Pair<PictureStallJudge.Kind, String>? = when {
    !sample.hasVideo || !sample.shown ->
        PictureStallJudge.Kind.NOT_WATCHING to
            "no picture is being watched (hasVideo=${sample.hasVideo} shown=${sample.shown})"
    !sample.onScreen ->
        PictureStallJudge.Kind.NOT_WATCHING to
            "no picture is on screen, so a frame that is not drawn is not a stall (onScreen=false: " +
            "the video has no surface to draw on, as when the player page is not open or the app is in the background)"
    sample.buffering -> PictureStallJudge.Kind.BUFFERING to "buffering, so nothing is expected to draw"
    !sample.playing -> PictureStallJudge.Kind.NOT_PLAYING to "not playing, so nothing is expected to draw"
    else -> null
}

private fun starvedDecoder(sample: PictureStallJudge.Sample): PictureStallJudge.Verdict? {
    if (sample.rendered == null) return null
    if (BufferingCause.of(sample.aheadMs) != BufferingCause.Culprit.DECODER) return null
    val why = "${BufferingCause.describe(sample.aheadMs)} " +
        "(rendered=${sample.rendered} droppedLate=${sample.droppedLate ?: "n/a"} while the sound froze)"
    return PictureStallJudge.Verdict(PictureStallJudge.Kind.STEP_DOWN, 0L, why, decoder = true)
}

private fun describe(sample: PictureStallJudge.Sample): String =
    "rendered=${sample.rendered ?: "n/a"} droppedLate=${sample.droppedLate ?: "n/a"} " +
        "positionMs=${sample.positionMs ?: "n/a"}"

private fun capNote(bufferedMs: Long): String =
    "window reset: buffering for ${bufferedMs}ms, over the ${PictureStallJudge.BUFFERING_RESET_MS}ms cap"

private fun countedSince(now: Int?, then: Int?): Int = if (now == null || then == null) 0 else now - then

private fun PictureStallJudge.Verdict.noted(note: String?): PictureStallJudge.Verdict =
    if (note == null) this else PictureStallJudge.Verdict(kind, idleMs, why, dropRatio, note, decoder)
