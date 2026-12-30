package com.dewijones92.totum.ui.queue

import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.queueGroupHeaderKey
import com.dewijones92.totum.domain.TimeLeft

internal sealed interface QueueRowSpec {
    val key: String
    val index: Int

    data class GroupHeading(
        override val index: Int,
        val group: QueueGroup,
        val isFirstRun: Boolean,
        val groupSize: Int,
        override val key: String,
    ) : QueueRowSpec

    data class UngroupedHeading(override val index: Int, val runSize: Int, override val key: String) : QueueRowSpec

    data class Entry(override val index: Int, override val key: String) : QueueRowSpec
}

internal data class QueueLayout(
    val queue: QueueSnapshot,
    val rows: List<QueueRowSpec>,
    val blockCount: Int,
    val timesLeft: Map<String, TimeLeft> = emptyMap(),
) {
    val entries: List<QueueEntry> get() = queue.entries
    val playingAt: Int get() = queue.currentIndex
    val addedKnown: Boolean by lazy { entries.any { it.addedAt != null } }
    val places: Map<String, GroupPlace> by lazy { placesByRow(rows, entries, playingAt) }
    val hidden: Map<String, Int> by lazy { hiddenByGroup(rows, entries) }

    /** The places in [rows] of every heading, in order. */
    val headings: List<Int> by lazy { rows.indices.filter { rows[it] !is QueueRowSpec.Entry } }
}

internal fun queueRows(
    entries: List<QueueEntry>,
    collapsed: Set<String>,
    dragging: Boolean,
    playing: Int = -1,
): List<QueueRowSpec> {
    val groupSizes = HashMap<String, Int>()
    entries.forEach { entry -> entry.group?.let { groupSizes.merge(it.id, 1, Int::plus) } }
    val hasGroups = groupSizes.isNotEmpty()
    val seen = HashSet<String>()
    val rows = ArrayList<QueueRowSpec>(entries.size + groupSizes.size)
    var ungroupedRunEnd = -1
    val playingRunStart = runStartOf(entries, playing)
    entries.forEachIndexed { index, entry ->
        val group = entry.group
        if (group != null) {
            val startsRun = entries.getOrNull(index - 1)?.group?.id != group.id
            val isFirstRun = seen.add(group.id)
            if (startsRun && (headed(isFirstRun, group.id in collapsed, dragging) || index == playingRunStart)) {
                val key = if (isFirstRun) queueGroupHeaderKey(group.id) else "group-$index-${group.id}"
                rows += QueueRowSpec.GroupHeading(index, group, isFirstRun, groupSizes.getValue(group.id), key)
            }
        } else if (hasGroups && index > ungroupedRunEnd) {
            var end = index
            while (end + 1 < entries.size && entries[end + 1].group == null) end++
            ungroupedRunEnd = end
            rows += QueueRowSpec.UngroupedHeading(index, end - index + 1, "ungrouped-$index")
        }
        if (shown(group, collapsed, index == playing)) rows += QueueRowSpec.Entry(index, entry.item.item.id.value)
    }
    return rows
}

private fun shown(group: QueueGroup?, collapsed: Set<String>, playing: Boolean): Boolean =
    group == null || group.id !in collapsed || playing

private fun runStartOf(entries: List<QueueEntry>, playing: Int): Int {
    val group = entries.getOrNull(playing)?.group ?: return -1
    var start = playing
    while (start > 0 && entries[start - 1].group?.id == group.id) start--
    return start
}

private fun headed(isFirstRun: Boolean, collapsed: Boolean, dragging: Boolean): Boolean =
    isFirstRun || (!collapsed && !dragging)
