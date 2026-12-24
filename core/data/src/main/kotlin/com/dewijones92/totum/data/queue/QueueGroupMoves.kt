package com.dewijones92.totum.data.queue

import kotlinx.serialization.Serializable

public data class QueueBlock(public val groupId: String?, public val entries: List<QueueEntry>)

@Serializable
public enum class GroupDestination { TOP, BOTTOM, NEXT }

public fun List<QueueEntry>.blocks(): List<QueueBlock> {
    val order = mutableListOf<Pair<String?, MutableList<QueueEntry>>>()
    val byGroup = HashMap<String, MutableList<QueueEntry>>()
    forEach { entry ->
        val id = entry.group?.id
        val members = id?.let(byGroup::get)
        if (members != null) {
            members += entry
        } else {
            val fresh = mutableListOf(entry)
            id?.let { byGroup[it] = fresh }
            order += id to fresh
        }
    }
    return order.map { (id, members) -> QueueBlock(id, members) }
}

public fun QueueSnapshot.movingGroupPast(groupId: String, target: Int): QueueSnapshot {
    val first = entries.indexOfFirst { it.group?.id == groupId }
    if (first < 0 || target !in entries.indices || entries[target].group?.id == groupId) return this
    val moving = entries.filter { it.group?.id == groupId }
    val others = entries.filterNot { it.group?.id == groupId }
    val runs = others.runs()
    val run = runs.indexOfFirst { entries[target] in it }
    val at = runs.take(if (target > first) run + 1 else run).sumOf { it.size }
    return rebuiltFrom(others.take(at) + moving + others.drop(at))
}

public fun List<QueueEntry>.runs(): List<List<QueueEntry>> = fold(
    mutableListOf<MutableList<QueueEntry>>()
) { runs, entry ->
    val last = runs.lastOrNull()
    val id = entry.group?.id
    if (id != null && last != null && last.last().group?.id == id) last += entry else runs += mutableListOf(entry)
    runs
}

public fun QueueSnapshot.movingGroup(groupId: String, destination: GroupDestination): QueueSnapshot {
    val current = current
    val moving = when {
        destination == GroupDestination.NEXT && current?.group?.id == groupId ->
            entries.drop(currentIndex + 1).filter { it.group?.id == groupId }
        else -> entries.filter { it.group?.id == groupId }
    }
    if (moving.isEmpty()) return this
    if (destination == GroupDestination.NEXT) {
        return placingNext(moving.mapTo(HashSet()) { it.item.item.id }, moving)
    }
    val others = entries.filterNot { it in moving }
    val reordered = when (destination) {
        GroupDestination.TOP -> moving + others
        GroupDestination.BOTTOM, GroupDestination.NEXT -> others + moving
    }
    return rebuiltFrom(reordered)
}

public fun QueueSnapshot.groupLabel(id: String): String = "$id x${entries.count { it.group?.id == id }}"

public fun List<QueueEntry>.groupedBlockCount(): Int = blocks().count { it.groupId != null }

public fun QueueSnapshot.rebuiltFrom(reordered: List<QueueEntry>): QueueSnapshot {
    val current = current
    return copy(
        entries = reordered,
        currentIndex = current?.let(reordered::indexOf)?.takeIf { it >= 0 } ?: currentIndex,
    )
}
