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
        if (until - (last ?: startUs) <= (if (last == null) LATE_US else LONGEST_HOLE_US)) return emptyList()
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

    public companion object {
        /** So long a picture simply stays up. Only what is longer than this is sure to get a picture of its own. */
        public const val LONGEST_HOLE_US: Long = 500_000L
        private const val SECOND_US = 1_000_000L
        private const val GAP_PARTS = 3
        private const val WHOLE_PARTS = 4
        private const val LATE_US = 100_000L
    }
}

/**
 * Pictures come out in order, each once, also where a file says otherwise.
 *
 * An MPEG-2 file writes down the time of only a few pictures. Media3 counts on from those in the order in which the
 * pictures are stored, which is not the order in which they are shown. So with [isCountedOn] only a time that the file
 * wrote is believed, and every other picture comes when the one shown before it has had its time. A counted time is
 * known by being exactly a step after the one stored before it.
 */
public class PictureOrder(private val isCountedOn: Boolean = false) {
    private var storedUs: Long? = null
    private var sinceBeforeUs = 0L
    private var stepUs: Long? = null
    private var shownUs: Long? = null
    private var isShownLonger = false
    private var lateUs = 0L

    /**
     * For each picture as it is stored. What this gives goes through the decoder as its time, to [placeOf]. A film on
     * the DVD of a country with 60 Hz says of every other picture that it stays up half a step longer ([isLonger]).
     */
    public fun marked(saidUs: Long, isLonger: Boolean = false): Long {
        val sinceUs = storedUs?.let { saidUs - it } ?: 0L
        val isAStep = sinceUs in 1..LONGEST_STEP_US
        val isCounted = isCountedOn && isAStep && sinceUs.isAbout(stepUs ?: sinceUs)
        if (isAStep && (stepUs == null || sinceUs.isAbout(sinceBeforeUs))) stepUs = sinceUs
        sinceBeforeUs = sinceUs
        storedUs = saidUs
        val marks = (if (isCounted) 0L else WRITTEN) or (if (isLonger) LONGER else 0L)
        return saidUs and (WRITTEN or LONGER).inv() or marks
    }

    /** For each picture as it is shown. One that lags behind the times in the file catches up a little at each step. */
    public fun placeOf(markedUs: Long): Long {
        val atUs = shownUs?.let { after(it, markedUs) } ?: markedUs
        shownUs = atUs
        isShownLonger = markedUs and LONGER != 0L
        return atUs
    }

    private fun after(last: Long, markedUs: Long): Long {
        val step = stepUs ?: USUAL_STEP_US
        val next = last + if (isShownLonger) step * FIELDS_OF_A_LONGER / FIELDS else step
        if (markedUs and WRITTEN != 0L) {
            val soonest = if (lateUs == 0L) last + 1 else next
            lateUs = if (markedUs >= soonest) 0 else next - markedUs
            if (lateUs == 0L) return markedUs
        }
        val sooner = minOf(lateUs, step / CATCHES_UP)
        lateUs -= sooner
        return next - sooner
    }

    private fun Long.isAbout(other: Long) = abs(this - other) < NEARLY_US

    private companion object {
        /** The last two bits of a time, millionths of a second: the file wrote it, and the picture stays up longer. */
        const val WRITTEN = 1L
        const val LONGER = 2L
        const val FIELDS = 2
        const val FIELDS_OF_A_LONGER = 3
        const val NEARLY_US = 1_000L
        const val USUAL_STEP_US = 40_000L
        const val LONGEST_STEP_US = 50_000L
        const val CATCHES_UP = 5
    }
}
