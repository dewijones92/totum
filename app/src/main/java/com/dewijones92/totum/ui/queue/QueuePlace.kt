package com.dewijones92.totum.ui.queue

import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import com.dewijones92.totum.ui.common.ListPlace

/** What belongs at the top of the list once the queue, or what is folded in it, has changed. */
internal sealed interface PlaceAfter {
    data class Heading(val key: String, val groupId: String) : PlaceAfter
    data class Item(val id: String) : PlaceAfter
    data object End : PlaceAfter
}

/** The heading that stays at the top while [firstRow] is the first row on screen; null when none has to. */
internal fun QueueLayout.pinnedHeading(firstRow: Int): Int? {
    val found = headings.binarySearch(firstRow)
    return if (found >= 0) null else headings.getOrNull(-found - 2)
}

internal fun QueueLayout.isInGroup(row: Int, groupId: String): Boolean =
    rows.getOrNull(row)?.let { entries[it.index].group?.id } == groupId

/** What follows a group that is about to leave the place where [row] is. */
internal fun QueueLayout.afterTheGroup(groupId: String, row: Int): PlaceAfter =
    entries.subList(rows[row].index, entries.size).firstOrNull { it.group?.id != groupId }
        ?.let { PlaceAfter.Item(it.item.item.id.value) }
        ?: PlaceAfter.End

/** The row to show for [place]: an item that begins a run is shown with the heading of that run. */
internal fun QueueLayout.rowFor(place: PlaceAfter): Int? = when (place) {
    is PlaceAfter.Heading -> rows.indexOfFirst { it.key == place.key }.takeIf { it >= 0 } ?: headingOf(place.groupId)
    is PlaceAfter.Item -> entries.indexOfFirst { it.item.item.id.value == place.id }.takeIf { it >= 0 }?.let { at ->
        rows.indexOfFirst { it.index == at }.takeIf { it >= 0 } ?: entries[at].group?.let { headingOf(it.id) }
    }
    PlaceAfter.End -> rows.lastIndex.takeIf { it >= 0 }
}

private fun QueueLayout.headingOf(groupId: String): Int? =
    rows.indexOfFirst { it is QueueRowSpec.GroupHeading && it.group.id == groupId }.takeIf { it >= 0 }

/** Where the reader is in the queue's list: which row goes to the top when the group they are in changes (ADR 325). */
@Stable
internal class QueuePlace(list: LazyListState, clock: () -> Long = SystemClock::uptimeMillis) {
    val inList = ListPlace(list, clock)
    private var layout: QueueLayout? = null

    val firstRow: Int get() = inList.list.firstVisibleItemIndex - ROWS_ABOVE_THE_QUEUE

    /** Groups are folded or opened: stay at the heading held at the top of the list, if its group is one of them. */
    fun folding(isOneOfThem: (String) -> Boolean) {
        val now = layout ?: return
        val pinned = now.pinnedHeading(firstRow)?.let { now.rows[it] } as? QueueRowSpec.GroupHeading ?: return
        if (isOneOfThem(pinned.group.id)) waitFor(PlaceAfter.Heading(pinned.key, pinned.group.id))
    }

    /**
     * [change] moves or removes the group: what came after it takes its place, if the top of the list is inside it.
     * A change that changed nothing (the group is at the top already) leaves no wish for the next one to pick up.
     */
    fun leaving(groupId: String, change: () -> Boolean) {
        val now = layout
        if (now != null && now.isInGroup(firstRow, groupId)) waitFor(now.afterTheGroup(groupId, firstRow))
        if (!change()) inList.forget()
    }

    fun drawn(now: QueueLayout) {
        if (now === layout) return
        layout = now
        inList.drawn(now.rows)
    }

    private fun waitFor(place: PlaceAfter) = inList.showNext("$place") {
        layout?.let { now ->
            now.rowFor(place)?.let { row ->
                ListPlace.Top(row + ROWS_ABOVE_THE_QUEUE, underAHeading = now.pinnedHeading(row) != null)
            }
        }
    }
}
