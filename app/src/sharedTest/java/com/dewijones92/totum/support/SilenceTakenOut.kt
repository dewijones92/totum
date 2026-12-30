package com.dewijones92.totum.support

/**
 * How much silence the player took out of the last [audioMs] of sound that it was given, by its own count.
 *
 * The count is the same on any machine: a slow one takes longer to play the sound, and does not cut less of it.
 * It is in the line that the player writes when a stretch of sound is over: at a seek, a change of speed or a stop. The
 * end of the recording alone does not write it.
 */
class SilenceTakenOut(log: List<String>, audioMs: Long) {

    val stretches: List<String>

    val totalMs: Long

    init {
        var given = 0L
        val last = log.mapNotNull(STRETCH::find).asReversed().takeWhile { line ->
            given += line.groupValues[OUT_OF].toLong()
            given <= audioMs + ROUNDING_MS
        }
        stretches = last.map { it.value }.asReversed()
        totalMs = last.sumOf { it.groupValues[TAKEN_OUT].toLong() }
    }

    private companion object {
        val STRETCH = Regex("this stretch: cut \\d+ pause\\(s\\), removed (\\d+)ms from (\\d+)ms of audio")
        const val TAKEN_OUT = 1
        const val OUT_OF = 2

        // A compressed file is a few frames longer than the sound that was put into it.
        const val ROUNDING_MS = 500L
    }
}
