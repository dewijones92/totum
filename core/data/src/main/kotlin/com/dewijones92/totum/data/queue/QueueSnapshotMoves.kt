package com.dewijones92.totum.data.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId

public fun QueueSnapshot.movingBefore(id: MediaItemId, anchor: MediaItemId): QueueSnapshot {
    val moving = entries.firstOrNull { it.item.item.id == id } ?: return this
    val without = entries.filterNot { it.item.item.id == id }
    val at = without.indexOfFirst { it.item.item.id == anchor }
    if (at < 0) return this
    val reordered = without.toMutableList().apply { add(at, moving) }
    return copy(entries = reordered, currentIndex = reordered.indexOfFirst { it.item.item.id == anchor })
}

public fun QueueSnapshot.movingTo(
    id: MediaItemId,
    index: Int,
    cursorOn: MediaItemId,
    fallback: Int,
): QueueSnapshot {
    val moving = entries.firstOrNull { it.item.item.id == id } ?: return this
    val without = entries.filterNot { it.item.item.id == id }
    val reordered = without.toMutableList().apply { add(index.coerceIn(0, without.size), moving) }
    val cursor = reordered.indexOfFirst { it.item.item.id == cursorOn }
    return copy(entries = reordered, currentIndex = if (cursor >= 0) cursor else fallback)
}

public fun QueueSnapshot.movingAll(ids: List<MediaItemId>, toTop: Boolean): QueueSnapshot {
    val byId = entries.associateBy { it.item.item.id }
    val chosen = ids.distinct().mapNotNull(byId::get)
    if (chosen.isEmpty()) return this
    val moving = chosen.mapTo(HashSet()) { it.item.item.id }
    val rest = entries.filterNot { it.item.item.id in moving }
    val reordered = if (toTop) chosen + rest else rest + chosen
    val playing = current ?: return copy(entries = reordered)
    return copy(entries = reordered, currentIndex = reordered.indexOfFirst { it === playing })
}

public fun QueueSnapshot.movingBeside(
    anchor: MediaItemId,
    after: Boolean,
    moves: (QueueEntry) -> Boolean,
): QueueSnapshot {
    val (moving, staying) = entries.partition(moves)
    val at = staying.indexOfFirst { it.item.item.id == anchor }
    if (moving.isEmpty() || at < 0) return this
    val slot = if (after) at + 1 else at
    return rebuiltFrom(staying.take(slot) + moving + staying.drop(slot))
}

public fun QueueSnapshot.puttingBack(entry: QueueEntry, index: Int): QueueSnapshot {
    val id = entry.item.item.id
    if (entries.any { it.item.item.id == id }) {
        Diag.log("queue", "restore ${id.value}: already back in the queue — undo ignored, newer add wins")
        return this
    }
    val at = index.coerceIn(0, entries.size)
    val moved = currentIndex != QueueSnapshot.NOTHING_PLAYING && at <= currentIndex
    return copy(
        entries = entries.take(at) + entry + entries.drop(at),
        currentIndex = if (moved) currentIndex + 1 else currentIndex,
    )
}
