package com.dewijones92.totum.playback

/**
 * Takes [turn] after turn. It is false when nothing moved for [standsStillMs]: a decoder that hangs would hold its
 * thread for good. [stillWanted] throws when somebody cancelled.
 */
internal fun untilFinished(
    stillWanted: () -> Unit,
    standsStillMs: Long = STANDS_STILL_MS,
    clock: () -> Long = { System.nanoTime() / NANOS_PER_MS },
    turn: () -> Turn,
): Boolean {
    var movedAt = clock()
    while (true) {
        stillWanted()
        when (turn()) {
            Turn.FINISHED -> return true
            Turn.MOVED -> movedAt = clock()
            Turn.NOTHING -> if (clock() - movedAt >= standsStillMs) return false
        }
    }
}

internal enum class Turn { MOVED, NOTHING, FINISHED }

internal const val STANDS_STILL_MS = 5_000L
private const val NANOS_PER_MS = 1_000_000L
