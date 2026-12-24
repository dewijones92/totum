package com.dewijones92.totum.queue

import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem

internal fun QueueSnapshot.aheadIn(groupId: String): List<QueueEntry> = upNext.filter { it.group?.id == groupId }

internal fun QueueSnapshot.replacingAhead(group: QueueGroup, items: List<PlayableItem>): QueueSnapshot {
    val first = entries.indices.firstOrNull { it > place && entries[it].group?.id == group.id }
    val going = aheadIn(group.id).mapTo(HashSet<MediaItemId>()) { it.item.item.id }
    val staying = entries.filterNot { it.item.item.id in going }
    val held = staying.mapTo(HashSet()) { it.item.item.id }
    val fresh = items.distinctBy { it.item.id }.filterNot { it.item.id in held }
    if (fresh.isEmpty()) return this
    if (first == null) return addedTo(group, fresh, GroupSpot.END)
    return copy(
        entries = staying.take(first) + fresh.map { QueueEntry(it, group) } + staying.drop(first),
    )
}

internal fun PlaybackQueue.replaceAhead(group: QueueGroup, items: List<PlayableItem>) =
    reorder("re-tune \"${group.title}\" with ${items.size} new song(s)") { it.replacingAhead(group, items) }
