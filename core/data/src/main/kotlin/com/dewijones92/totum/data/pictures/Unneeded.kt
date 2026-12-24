package com.dewijones92.totum.data.pictures

internal class Unneeded<K>(private val keepMs: Long, private val now: () -> Long) {
    private val since = HashMap<K, Long>()

    val nextDueAt: Long? get() = since.values.minOrNull()?.plus(keepMs)

    fun due(held: Set<K>, needed: Set<K>): Set<K> {
        val unneeded = held - needed
        since.keys.retainAll(unneeded)
        unneeded.forEach { since.putIfAbsent(it, now()) }
        val due = since.filterValues { now() - it >= keepMs }.keys.toSet()
        since.keys.removeAll(due)
        return due
    }
}
