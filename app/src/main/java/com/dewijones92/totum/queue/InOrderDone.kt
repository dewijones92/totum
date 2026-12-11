package com.dewijones92.totum.queue

import com.dewijones92.totum.data.queue.placingInOrder
import com.dewijones92.totum.domain.MediaItemId

class InOrderDone internal constructor(val placed: Int, val undo: SortUndo)

fun PlaybackQueue.placeInOrder(ids: List<MediaItemId>, queueName: String): InOrderDone {
    val before = state.value
    var placed = 0
    reorder("put ${ids.size} in order") { snapshot ->
        snapshot.placingInOrder(ids, queueName).also { placed = it.placed.size }.snapshot
    }
    return InOrderDone(placed, SortUndo(before, state.value, "ordering"))
}
