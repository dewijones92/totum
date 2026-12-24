package com.dewijones92.totum.targets

import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.applying
import com.dewijones92.totum.data.targets.TargetCaptions
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.toSnapshot
import com.dewijones92.totum.data.targets.toTargetEntry
import com.dewijones92.totum.domain.canonicalItemId

internal class EditOverlay(val edit: QueueEdit, seen: TargetState) {
    val id: String = seen.target.id
    val before: QueueSnapshot = seen.toSnapshot()
    val after: QueueSnapshot = before.applying(edit, seen.target.label)

    val changesNothing: Boolean
        get() = !edit.startsAnItem && before.entries == after.entries && before.currentIndex == after.currentIndex

    val regroups: Boolean by lazy {
        val was = before.entries.associate { it.key() to it.group }
        after.entries.any { was[it.key()] != it.group }
    }

    private val rank: Map<String, Int> =
        after.entries.withIndex().associate { (index, entry) -> entry.key() to index }
    private val groups: Map<String, QueueGroup?> = after.entries.associate { it.key() to it.group }

    val removed: List<String> = before.entries.map { it.key() }.filter { it !in rank }
    private val gone = removed.toSet()
    private val added: List<TargetEntry> = before.entries.mapTo(HashSet()) { it.key() }
        .let { held -> after.entries.filter { it.key() !in held } }
        .map { it.toTargetEntry() }

    private val starts: String? = edit.starts(after)?.value
        ?: before.current?.takeIf { seen.playing && it.key() in gone && edit !is QueueEdit.Clear }
            ?.let { after.entries.getOrNull(after.place + 1)?.key() }

    val order: List<String> get() = after.entries.map { it.key() }

    fun over(fresh: TargetState): TargetState {
        val kept = fresh.entries.filter { it.key() !in gone }
        val held = kept.mapTo(HashSet()) { it.key() }
        val (named, others) = (kept + added.filter { it.key() !in held }).partition { it.key() in rank }
        val entries = named.sortedBy { rank.getValue(it.key()) }.map(::regrouped) + others
        val playing = fresh.current?.key()?.takeIf { it !in gone }
        val movesTo = starts?.takeIf { edit.startsAnItem || playing == null }
        val current = movesTo ?: playing
        val shown = fresh.copy(
            entries = entries,
            at = if (current == null) QueueSnapshot.NOTHING_PLAYING else entries.indexOfFirst { it.key() == current },
            anchor = after.anchor?.value.takeIf { current == null },
            entriesUnchanged = false,
        )
        return when {
            current == playing && playing != null -> shown
            current != null -> shown.withoutWhatPlayed(starting = true)
            fresh.current == null -> shown
            else -> shown.withoutWhatPlayed(starting = false)
        }
    }

    private fun regrouped(entry: TargetEntry): TargetEntry {
        val group = groups[entry.key()]
        if (group?.id == entry.groupId && group?.title == entry.groupTitle) return entry
        return entry.copy(groupId = group?.id, groupTitle = group?.title)
    }
}

private fun TargetState.withoutWhatPlayed(starting: Boolean): TargetState = copy(
    playing = false,
    starting = starting,
    positionMs = 0,
    durationMs = null,
    skips = null,
    captions = TargetCaptions(captions.on, captions.language),
)

private fun QueueEntry.key(): String = item.item.id.value

private fun TargetEntry.key(): String = canonicalItemId(item.itemId)
