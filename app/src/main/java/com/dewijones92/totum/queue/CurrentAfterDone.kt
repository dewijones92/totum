package com.dewijones92.totum.queue

import com.dewijones92.totum.data.queue.CurrentPlacement
import com.dewijones92.totum.data.queue.placingCurrentAfter
import com.dewijones92.totum.domain.MediaItemId

class CurrentAfterDone internal constructor(val moved: Boolean, val why: String, val undo: SortUndo)

fun PlaybackQueue.placeCurrentAfter(anchor: MediaItemId, queueName: String, reason: String): CurrentAfterDone {
    val before = state.value
    var placement: CurrentPlacement? = null
    reorder("put the playing item after ${anchor.value} ($reason)") { snapshot ->
        snapshot.placingCurrentAfter(anchor, queueName).also { placement = it }.snapshot
    }
    val done = placement
    return CurrentAfterDone(
        moved = done?.moved == true,
        why = done?.why ?: "the queue was still loading",
        undo = SortUndo(before, state.value, "placing the playing item"),
    )
}
