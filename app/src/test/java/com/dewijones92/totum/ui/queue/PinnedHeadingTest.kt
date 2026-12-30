package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.lazy.LazyListState
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.ui.common.RowSpan
import com.dewijones92.totum.ui.common.coveredAtTheTop
import com.dewijones92.totum.ui.common.fillsThePage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinnedHeadingTest {

    private fun entry(id: String, group: String? = null) = QueueEntry(
        MediaItem(MediaItemId(id), SourceId("s"), id, publishedAt = null, duration = null).asPlayable(),
        group?.let { QueueGroup(it, "Group $it") },
    )

    private fun layout(entries: List<QueueEntry>, folded: Set<String> = emptySet()) =
        QueueLayout(QueueSnapshot(entries, 0), queueRows(entries, folded, dragging = false), blockCount = 1)

    private val queue = listOf(
        entry("a"),
        entry("b1", "B"),
        entry("b2", "B"),
        entry("b3", "B"),
        entry("c"),
        entry("b4", "B"),
        entry("d1", "D"),
        entry("d2", "D"),
    )

    private fun without(group: String) = queue.filter { it.group?.id != group }

    private fun QueueLayout.keyAt(row: Int?) = row?.let { rows[it].key }

    @Test
    fun `each row is under the heading of its own run`() {
        val layout = layout(queue)
        val over = layout.rows.indices.associate { layout.rows[it].key to layout.keyAt(layout.pinnedHeading(it)) }

        val headingOfB = layout.rows[2].key
        val headingOfD = layout.rows[10].key
        assertEquals("ungrouped-0", over["a"])
        assertEquals(listOf(headingOfB, headingOfB, headingOfB), listOf("b1", "b2", "b3").map(over::get))
        assertEquals("ungrouped-4", over["c"])
        assertEquals("group-5-B", over["b4"])
        assertEquals(listOf(headingOfD, headingOfD), listOf("d1", "d2").map(over::get))
    }

    @Test
    fun `nothing is pinned above the rows, at a heading itself, or in a queue with no groups`() {
        val layout = layout(queue)
        assertNull(layout.pinnedHeading(-1))
        layout.headings.forEach { assertNull(layout.pinnedHeading(it)) }

        val plain = layout(listOf(entry("a"), entry("c")))
        assertTrue(plain.headings.isEmpty())
        assertNull(plain.pinnedHeading(1))
    }

    @Test
    fun `when a group goes, what came after it is shown`() {
        val before = layout(queue)
        val inB = before.rows.indexOfFirst { it.key == "b2" }
        val inTheSecondRun = before.rows.indexOfFirst { it.key == "b4" }
        val inD = before.rows.indexOfFirst { it.key == "d2" }

        assertTrue(before.isInGroup(inB, "B"))
        assertFalse(before.isInGroup(inB, "D"))
        assertFalse(before.isInGroup(-1, "B"))
        assertEquals(PlaceAfter.Item("c"), before.afterTheGroup("B", inB))
        assertEquals(PlaceAfter.Item("d1"), before.afterTheGroup("B", inTheSecondRun))
        assertEquals(PlaceAfter.End, before.afterTheGroup("D", inD))
    }

    @Test
    fun `an item that begins a run is shown with its heading, any other by itself`() {
        val after = layout(without("B"))

        assertEquals("c", after.keyAt(after.rowFor(PlaceAfter.Item("c"))))
        assertEquals("ungrouped-0", after.keyAt(after.pinnedHeading(after.rowFor(PlaceAfter.Item("c"))!!)))
        val headingOfD = after.rows[after.rowFor(PlaceAfter.Item("d1"))!!] as QueueRowSpec.GroupHeading
        assertEquals("D", headingOfD.group.id)
        assertEquals("d2", after.keyAt(after.rowFor(PlaceAfter.End)))
        assertNull(after.rowFor(PlaceAfter.Item("gone")))
    }

    @Test
    fun `folding stays at the heading, the first one when that of a later run goes`() {
        val open = layout(queue)
        val folded = layout(queue, folded = setOf("B"))
        val first = open.rows[2].key

        assertEquals(first, folded.keyAt(folded.rowFor(PlaceAfter.Heading(first, "B"))))
        assertEquals(first, folded.keyAt(folded.rowFor(PlaceAfter.Heading("group-5-B", "B"))))
        assertEquals("a hidden item is shown by its heading", first, folded.keyAt(folded.rowFor(PlaceAfter.Item("b4"))))
    }

    private fun placeInB() =
        QueuePlace(LazyListState(firstVisibleItemIndex = ROWS_ABOVE_THE_QUEUE + 4), clock = { 0L }).also {
            it.drawn(layout(queue))
        }

    @Test
    fun `the list goes to what came after a group that left`() {
        val place = placeInB()

        place.leaving("B") { true }
        place.drawn(layout(without("B")))

        assertEquals("c", layout(without("B")).keyAt(place.firstRow))
    }

    @Test
    fun `a move that changed nothing leaves the next change alone`() {
        val place = placeInB()
        val before = place.firstRow

        place.leaving("B") { false }
        place.drawn(layout(queue + entry("d3", "D")))

        assertEquals(before, place.firstRow)
    }

    @Test
    fun `the pinned heading covers rows on purpose, and rows over rows are still a fault`() {
        val heading = RowSpan("h", offset = 0, size = 60)
        val under = RowSpan("r1", offset = -40, size = 80)
        val next = RowSpan("r2", offset = 40, size = 80)
        val onTopOfNext = RowSpan("r3", offset = 100, size = 80)
        val isHeading = { key: Any -> key == "h" }

        assertEquals(60, coveredAtTheTop(listOf(heading, under, next)))
        assertEquals(0, coveredAtTheTop(listOf(heading, RowSpan("r1", offset = 60, size = 80))))
        assertEquals(0, coveredAtTheTop(listOf(heading)))
        assertEquals(emptyList<Pair<RowSpan, RowSpan>>(), overlapsIn(listOf(heading, under, next), isHeading))
        assertEquals(listOf(next to onTopOfNext), overlapsIn(listOf(heading, under, next, onTopOfNext), isHeading))
    }

    @Test
    fun `a heading over a quarter of the list is too tall to stay whole`() {
        assertFalse(fillsThePage(headingPx = 100, listPx = 400))
        assertTrue(fillsThePage(headingPx = 101, listPx = 400))
    }
}
