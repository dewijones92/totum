package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.shufflingTogether
import com.dewijones92.totum.data.queue.toMixIn
import com.dewijones92.totum.data.queue.togetherTitle
import com.dewijones92.totum.domain.MediaItemId
import kotlin.random.Random

private const val TOGETHER_PREFIX = "together:"

fun PlaybackQueue.shuffleTogether(ids: Set<MediaItemId>, fallbackTitle: String, random: Random = Random.Default): Int {
    val chosen = state.value.toMixIn(ids)
    if (chosen.size < 2) {
        Diag.log(
            "queue",
            "shuffle together: ${chosen.size} item(s) still to play of ${ids.size} ticked; nothing to mix",
        )
        return 0
    }
    val group = QueueGroup("$TOGETHER_PREFIX${System.currentTimeMillis()}", chosen.togetherTitle(fallbackTitle))
    val from = chosen.groupBy { it.group?.title ?: "ungrouped" }.mapValues { it.value.size }
    reorder("shuffle together x${chosen.size} as \"${group.title}\" from $from") {
        it.shufflingTogether(ids, group, random)
    }
    return chosen.size
}
