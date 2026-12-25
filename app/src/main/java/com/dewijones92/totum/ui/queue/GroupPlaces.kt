package com.dewijones92.totum.ui.queue

import com.dewijones92.totum.data.queue.QueueEntry

internal data class DrawnRow(val groupId: String?, val heading: Boolean = false)

internal data class GroupPlace(
    val groupId: String,
    val heading: Boolean,
    val first: Boolean,
    val last: Boolean,
    val holdsPlaying: Boolean,
) {
    val asHeading: GroupPlace get() = copy(heading = true, last = false)
    val underHeading: GroupPlace get() = copy(first = false)
}

internal fun groupPlaces(drawn: List<DrawnRow>, playingGroup: String?): List<GroupPlace?> =
    drawn.mapIndexed { at, row ->
        row.groupId?.let { id ->
            val next = drawn.getOrNull(at + 1)
            GroupPlace(
                groupId = id,
                heading = row.heading,
                first = row.heading || drawn.getOrNull(at - 1)?.groupId != id,
                last = next == null || next.heading || next.groupId != id,
                holdsPlaying = id == playingGroup,
            )
        }
    }

internal fun placesByRow(
    rows: List<QueueRowSpec>,
    entries: List<QueueEntry>,
    playingAt: Int,
): Map<String, GroupPlace> {
    val drawn = rows.map { row ->
        when (row) {
            is QueueRowSpec.GroupHeading -> DrawnRow(row.group.id, heading = true)
            is QueueRowSpec.UngroupedHeading -> DrawnRow(null, heading = true)
            is QueueRowSpec.Entry -> DrawnRow(entries[row.index].group?.id)
        }
    }
    val places = groupPlaces(drawn, entries.getOrNull(playingAt)?.group?.id)
    return buildMap { rows.forEachIndexed { at, row -> places[at]?.let { put(row.key, it) } } }
}

internal fun hiddenByGroup(rows: List<QueueRowSpec>, entries: List<QueueEntry>): Map<String, Int> {
    val hidden = HashMap<String, Int>()
    entries.forEach { entry -> entry.group?.let { hidden.merge(it.id, 1, Int::plus) } }
    rows.forEach { row ->
        if (row is QueueRowSpec.Entry) entries[row.index].group?.let { hidden.merge(it.id, -1, Int::plus) }
    }
    return hidden
}

internal fun panelsInWords(places: Collection<GroupPlace>, hidden: Map<String, Int>): String {
    val panels = places.count { it.first }
    val playing = places.firstOrNull { it.holdsPlaying }?.groupId
    val folded = hidden.count { it.value > 0 }
    return "$panels group panel(s), $folded group(s) folded; " + when (playing) {
        null -> "what is playing is in no group"
        else -> "what is playing is in $playing, which hides ${hidden[playing] ?: 0}"
    }
}
