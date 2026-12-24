package com.dewijones92.totum.data.queue

public fun QueueSnapshot.sortedAfterCurrent(
    sorter: (List<QueueEntry>) -> List<QueueEntry>,
    inGroup: (QueueGroup?) -> Boolean = { true },
): QueueSnapshot {
    val start = (place + 1).coerceAtLeast(0)
    val result = entries.toMutableList()
    entries.withIndex()
        .filter { it.index >= start && inGroup(it.value.group) }
        .groupBy { it.value.group?.id }
        .values
        .forEach { slots ->
            sorter(slots.map { it.value }).forEachIndexed { k, sorted -> result[slots[k].index] = sorted }
        }
    return copy(entries = result)
}
