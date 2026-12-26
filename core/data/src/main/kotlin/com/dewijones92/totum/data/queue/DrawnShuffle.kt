package com.dewijones92.totum.data.queue

import kotlin.random.Random

public data class DrawnShuffle(val edit: QueueEdit, val draws: Int)

/**
 * Draws seeds for [edit] until it changes the order of the queue, so that Shuffle is never pressed for nothing. Only
 * the draw is done again and never the shuffle: a Pi works out the order from the seed with its own, perhaps older,
 * copy of it. An edit that starts an item is seen to do something in any order, so its first seed is kept.
 */
public fun QueueSnapshot.drawingAShuffle(
    queueName: String,
    random: Random = Random.Default,
    edit: (seed: Long) -> QueueEdit,
): DrawnShuffle {
    var draws = 0
    while (true) {
        val drawn = edit(random.nextLong())
        draws++
        if (drawn.startsAnItem || draws == MOST_DRAWS) return DrawnShuffle(drawn, draws)
        val shuffled = applying(drawn, queueName)
        // A shuffle of fewer than two items gives back the very same queue, and no other seed would do more.
        if (shuffled === this || shuffled.order() != order()) return DrawnShuffle(drawn, draws)
    }
}

private fun QueueSnapshot.order() = entries.map { it.item.item.id }

internal const val MOST_DRAWS: Int = 20
