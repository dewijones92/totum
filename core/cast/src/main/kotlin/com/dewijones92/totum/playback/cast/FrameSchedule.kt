package com.dewijones92.totum.playback.cast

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
 * Some old files write down the time of only a few pictures, and what is reckoned for those between can run backwards
 * once they are decoded. A picture whose time does so comes one step after the one before it.
 */
public class PictureOrder {
    private var lastUs: Long? = null
    private var stepUs = USUAL_STEP_US

    public fun placeOf(saidUs: Long): Long {
        val last = lastUs
        val atUs = if (last == null || saidUs > last) saidUs else last + stepUs
        if (last != null && atUs - last in 1..LONGEST_STEP_US) stepUs = atUs - last
        lastUs = atUs
        return atUs
    }

    private companion object {
        const val USUAL_STEP_US = 40_000L
        const val LONGEST_STEP_US = 50_000L
    }
}
