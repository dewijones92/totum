package com.dewijones92.totum.data.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId

public class CurrentPlacement internal constructor(
    public val snapshot: QueueSnapshot,
    public val moved: Boolean,
    public val why: String,
)

public fun QueueSnapshot.placingCurrentAfter(anchor: MediaItemId, queueName: String): CurrentPlacement {
    val playing = current
    val from = currentIndex
    val to = entries.indexOfFirst { it.item.item.id == anchor }
    val refusal = when {
        playing == null -> "nothing is playing, so there is nothing to place"
        to < 0 -> "${anchor.value} is no longer queued"
        to == from -> "${anchor.value} is the playing item itself"
        to == from - 1 -> "the playing item already sits straight after ${anchor.value}"
        else -> null
    }
    if (playing == null || refusal != null) {
        Diag.log(
            "queue",
            "dewidebug current not placed after ${anchor.value} on $queueName: $refusal " +
                "[size=${entries.size} cursor=#$currentIndex anchorAt=#$to]",
        )
        return CurrentPlacement(this, moved = false, why = refusal ?: "nothing is playing")
    }
    val rest = entries.filterIndexed { index, _ -> index != from }
    val at = if (to < from) to + 1 else to
    val reordered = rest.take(at) + playing + rest.drop(at)
    val why = "moved ${playing.item.item.id.value} from #$from to #$at"
    Diag.log(
        "queue",
        "dewidebug current placed after ${anchor.value} (#$to) on $queueName: " +
            "${playing.item.item.id.value} #$from -> #$at [size=${entries.size} cursor=#$at " +
            "itemsBetween=${kotlin.math.abs(to - from) - 1} group=${playing.group?.id ?: "-"} " +
            "the play-next chain is left as it was]",
    )
    return CurrentPlacement(copy(entries = reordered, currentIndex = at), moved = true, why = why)
}
