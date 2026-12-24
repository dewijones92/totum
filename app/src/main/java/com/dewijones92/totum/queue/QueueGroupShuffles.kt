package com.dewijones92.totum.queue

import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.blocks
import com.dewijones92.totum.data.queue.groupLabel
import com.dewijones92.totum.data.queue.shufflingGroupOrder
import com.dewijones92.totum.data.queue.shufflingToPlay
import com.dewijones92.totum.data.queue.shufflingWithin
import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.PlayReason
import kotlin.random.Random

fun PlaybackQueue.shuffleGroup(id: String, random: Random = Random.Default) =
    reorder("shuffle inside group ${state.value.groupLabel(id)}") { it.shufflingWithin(id, random) }

fun PlaybackQueue.shuffleAndPlayGroup(
    id: String,
    random: Random = Random.Default,
    beforePlaying: (List<QueueEntry>) -> Unit = {},
) {
    reorder("shuffle and play group ${state.value.groupLabel(id)}") { it.shufflingToPlay(id, random) }
    beforePlaying(state.value.entries.filter { it.group?.id == id })
    val start = state.value.entries.indexOfFirst { it.group?.id == id }
    if (start >= 0) jumpTo(start, reason = PlayReason.Chosen(ChosenWay.SHUFFLE))
}

fun PlaybackQueue.shuffleGroupOrder(random: Random = Random.Default) =
    reorder("shuffle the order of ${state.value.upNext.blocks().size} block(s)") { it.shufflingGroupOrder(random) }
