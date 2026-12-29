package com.dewijones92.totum.support

/**
 * Whether a film's picture stayed with its sound while the player cut the pauses out of it.
 *
 * [drawn] are the numbers of the frames that reached the screen, [log] is what the player said meanwhile. The film is
 * made of equal parts of [framesPerPart] frames: first [framesPerTone] with sound, and then a pause.
 *
 * The share of drawn frames that come from the sound does not tell this. A slow machine draws fewer frames of the sound
 * and one more in most pauses, so its share falls although the picture is where the sound is. A picture that is behind
 * plays the pause instead, which is ten times as many frames.
 *
 * On a machine too slow to feed the player, playback can stop inside a pause and go on from there, and the picture then
 * shows the end of that pause. So half a pause may be drawn when the player says its output ran dry, and only then.
 */
class PictureWithTheSound(drawn: List<Int>, log: List<String>, framesPerPart: Int, framesPerTone: Int) {

    /** How many frames of each pause were drawn, from the first pause to the last. */
    val inEachPause: List<Int> = (0..(drawn.maxOrNull() ?: 0) / framesPerPart).map { part ->
        drawn.count { it / framesPerPart == part && it % framesPerPart >= framesPerTone }
    }

    /**
     * The player's own count of the frames it left out because the sound had already cut their pause. The count goes on
     * from one film to the next, so only what came on top of the lowest one in [log] is of this film.
     */
    val leftOut: Int = log.mapNotNull { LEFT_OUT.find(it)?.groupValues?.get(1)?.toInt() }
        .let { counts -> (counts.maxOrNull() ?: 0) - (counts.minOrNull() ?: 0) }

    private val mostInOnePause =
        if (log.any { RAN_DRY in it }) (framesPerPart - framesPerTone) / 2 else MOST_IN_ONE_PAUSE

    /** What is wrong, or null when the picture stayed with the sound. */
    val fault: String?
        get() {
            // Nothing follows the last pause, so there the picture has nothing to catch up with.
            val crossed = inEachPause.dropLast(1)
            val first = crossed.take(COMPARED)
            val last = crossed.takeLast(COMPARED)
            // Each of the last ones, so that one bad moment late in the film is not taken for falling behind.
            val eachIsWorse = (last.minOrNull() ?: 0) > (first.maxOrNull() ?: 0)
            return when {
                inEachPause.any { it > mostInOnePause } ->
                    "the picture played a pause that the sound had cut: over $mostInOnePause frames of it were drawn"
                eachIsWorse && last.sum() > 2 * maxOf(first.sum(), COMPARED) ->
                    "the picture falls further behind at each pause: ${first.sum()} frames of the first $COMPARED " +
                        "pauses were drawn, and ${last.sum()} of the last $COMPARED"
                leftOut < LEAST_LEFT_OUT ->
                    "the player left out $leftOut frames of the pauses it had cut, and $LEAST_LEFT_OUT is the least"
                else -> null
            }
        }

    private companion object {
        val LEFT_OUT = Regex("(\\d+) such frame\\(s\\) since this renderer started")

        const val RAN_DRY = "audio underrun"

        // Two are drawn before a cut is heard, and three on a slow machine. A pause that is played has thirty.
        const val MOST_IN_ONE_PAUSE = 7
        const val COMPARED = 3

        // The player says it at the first frame and at every 50th: 1, 50, 100 in this film, on fast and slow machines.
        const val LEAST_LEFT_OUT = 49
    }
}
