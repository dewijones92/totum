package com.dewijones92.totum.playback.cast

/**
 * Decides when a picture that draws nothing while the sound plays should step down a rung.
 *
 * One judge for every front end (ADR 203): the phone feeds it the renderer's frame counts, the Pi
 * feeds it the target's reported position, and both get the same answer and the same reason, so a
 * report can say why a step was or was not taken in one vocabulary.
 */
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
    )

    public enum class Kind { NOT_WATCHING, NOT_PLAYING, BUFFERING, MOVING, WAITING, NOTHING_TO_DRAW, GAVE_UP, STEP_DOWN }

    public class Verdict(public val kind: Kind, public val idleMs: Long, public val why: String) {
        public val stepDown: Boolean get() = kind == Kind.STEP_DOWN
    }

    private var baselined = false
    private var gaveUp = false
    private var progressAtMs = 0L
    private var lastRendered: Int? = null
    private var lastPositionMs: Long? = null
    private var droppedAtProgress: Int? = null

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
        } else {
            gaveUp = true
        }
    }

    public fun reset() {
        baselined = false
        gaveUp = false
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
    }

    private fun judgeRenderer(sample: Sample): Verdict {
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
        "rendered=${sample.rendered ?: "n/a"} droppedLate=${sample.droppedLate ?: "n/a"} positionMs=${sample.positionMs ?: "n/a"}"

    public companion object {
        public const val WINDOW_MS: Long = 10_000L
    }
}
