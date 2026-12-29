package com.dewijones92.totum.playback.cast

import kotlin.math.abs

/**
 * When a picture goes out. A film can begin late, stand still for minutes or end before its sound does. A TV that finds
 * a piece without a picture stops there, so what is up is shown again until something else comes.
 */
public class FrameSchedule(private val startUs: Long, private val endUs: Long, mostFps: Int) {
    private val gapUs = SECOND_US * GAP_PARTS / WHOLE_PARTS / mostFps
    private var lastUs: Long? = null

    public val nothingYet: Boolean get() = lastUs == null

    /** The times to show again what is up, before [untilUs]. With nothing up yet, what comes then goes there. */
    public fun holesBefore(untilUs: Long): List<Long> {
        val last = lastUs
        val until = untilUs.coerceAtMost(endUs)
        if (until - (last ?: startUs) <= (if (last == null) LATE_US else HOLE_US)) return emptyList()
        val holes = generateSequence(if (last == null) startUs else nextSecond(last), ::nextSecond)
            .takeWhile { it <= until - gapUs }
            .toList()
        if (holes.isNotEmpty()) lastUs = holes.last()
        return holes
    }

    public fun rest(): List<Long> = holesBefore(endUs)

    /** False for a picture that comes too soon after the last one, or that lies outside of what is asked for. */
    public fun takes(atUs: Long): Boolean {
        val last = lastUs
        val fits = atUs in startUs..<endUs && (last == null || atUs - last >= gapUs)
        if (fits) lastUs = atUs
        return fits
    }

    private fun nextSecond(us: Long): Long = (us / SECOND_US + 1) * SECOND_US

    private companion object {
        const val SECOND_US = 1_000_000L
        const val GAP_PARTS = 3
        const val WHOLE_PARTS = 4
        const val HOLE_US = 500_000L
        const val LATE_US = 100_000L
    }
}

/**
 * Pictures come out in order, each once, also where a file says otherwise.
 *
 * An MPEG-2 file writes down the time of only a few pictures. Media3 counts on from those in the order in which the
 * pictures are stored, which is not the order in which they are shown. So with [isCountedOn] only a time that the file
 * wrote is believed, and every other picture comes one step after the one shown before it. A counted time is known by
 * being exactly a step after the one stored before it.
 */
public class PictureOrder(private val isCountedOn: Boolean = false) {
    private var storedUs: Long? = null
    private var shownUs: Long? = null
    private var stepUs: Long? = null
    private var lateUs = 0L

    /** For each picture as it is stored. What this gives goes through the decoder as its time, to [placeOf]. */
    public fun marked(saidUs: Long): Long {
        val sinceUs = storedUs?.let { saidUs - it }
        val known = stepUs
        val isAStep = sinceUs != null && sinceUs in 1..LONGEST_STEP_US
        val isCounted = isCountedOn && isAStep && (known == null || abs(checkNotNull(sinceUs) - known) < NEARLY_US)
        if (isAStep) stepUs = sinceUs
        storedUs = saidUs
        return if (isCounted) saidUs and WRITTEN.inv() else saidUs or WRITTEN
    }

    /** For each picture as it is shown. One that lags behind the times in the file catches up a little at each step. */
    public fun placeOf(markedUs: Long): Long = (shownUs?.let { after(it, markedUs) } ?: markedUs).also { shownUs = it }

    private fun after(last: Long, markedUs: Long): Long {
        val step = stepUs ?: USUAL_STEP_US
        val next = last + step
        if (markedUs and WRITTEN != 0L) {
            val soonest = if (lateUs == 0L) last + 1 else next
            lateUs = if (markedUs >= soonest) 0 else next - markedUs
            if (lateUs == 0L) return markedUs
        }
        val sooner = minOf(lateUs, step / CATCHES_UP)
        lateUs -= sooner
        return next - sooner
    }

    private companion object {
        /** The last bit of a time, a millionth of a second, says whether the file wrote it. */
        const val WRITTEN = 1L
        const val NEARLY_US = 1_000L
        const val USUAL_STEP_US = 40_000L
        const val LONGEST_STEP_US = 50_000L
        const val CATCHES_UP = 5
    }
}
