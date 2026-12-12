package com.dewijones92.totum.common

internal class KeptRing(private val capacity: Int, private val retentionMs: Long) {

    private val byTag = LinkedHashMap<String, ArrayDeque<Breadcrumbs.Entry>>()
    private val squeezed = LinkedHashMap<String, Long>()
    private var size = 0

    @Synchronized
    fun add(entry: Breadcrumbs.Entry, now: Long) {
        byTag.getOrPut(entry.tag) { ArrayDeque() }.addLast(entry)
        size++
        while (size > capacity) squeeze(entry.tag)
        dropOlderThan(now - retentionMs)
    }

    @Synchronized
    fun addFirst(entry: Breadcrumbs.Entry) {
        byTag.getOrPut(entry.tag) { ArrayDeque() }.addFirst(entry)
        size++
    }

    @Synchronized
    fun all(): List<Breadcrumbs.Entry> = byTag.values.flatMap { it }

    @Synchronized
    fun squeezedByTag(): Map<String, Long> = LinkedHashMap(squeezed)

    @Synchronized
    fun clear() {
        byTag.clear()
        squeezed.clear()
        size = 0
    }

    private fun squeeze(adding: String) {
        val share = (capacity / byTag.size).coerceAtLeast(1)
        val victim = if ((byTag[adding]?.size ?: 0) > share) adding else fullest()
        val lines = byTag.getValue(victim)
        lines.removeFirst()
        size--
        squeezed[victim] = (squeezed[victim] ?: 0L) + 1
        if (lines.isEmpty()) byTag.remove(victim)
    }

    private fun fullest(): String =
        byTag.entries.maxWith(compareBy({ it.value.size }, { -it.value.first().atEpochMs })).key

    private fun dropOlderThan(cutoff: Long) {
        while (true) {
            val oldest = byTag.entries.minByOrNull { it.value.first().atEpochMs } ?: return
            if (oldest.value.first().atEpochMs >= cutoff) return
            oldest.value.removeFirst()
            size--
            if (oldest.value.isEmpty()) byTag.remove(oldest.key)
        }
    }
}
