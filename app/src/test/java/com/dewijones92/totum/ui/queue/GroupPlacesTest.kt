package com.dewijones92.totum.ui.queue

import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.queueGroupHeaderKey
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GroupPlacesTest {

    private fun entry(id: String, group: String? = null) = QueueEntry(
        MediaItem(MediaItemId(id), SourceId("s"), id, publishedAt = null, duration = null).asPlayable(),
        group?.let { QueueGroup(it, "Group $it") },
    )

    private fun layout(
        entries: List<QueueEntry>,
        playing: Int,
        collapsed: Set<String> = emptySet(),
        dragging: Boolean = false,
    ) = QueueLayout(QueueSnapshot(entries, playing), queueRows(entries, collapsed, dragging, playing), blockCount = 1)

    private fun QueueLayout.shape(): List<String> = rows.map { row ->
        val place = places[row.key]
        val ends = when {
            place == null -> "plain"
            place.first && place.last -> "whole"
            place.first -> "top"
            place.last -> "bottom"
            else -> "middle"
        }
        "${row.key} $ends${if (place?.holdsPlaying == true) " playing" else ""}"
    }

    @Test
    fun `a folded group with the playing song is one panel of the header and that song`() {
        val queue = listOf(entry("r1", "R"), entry("r2", "R"), entry("r3", "R"), entry("s1", "S"), entry("mine"))
        val layout = layout(queue, playing = 1, collapsed = setOf("R", "S"))

        assertEquals(
            listOf(
                "${queueGroupHeaderKey("R")} top playing",
                "r2 bottom playing",
                "${queueGroupHeaderKey("S")} whole",
                "ungrouped-4 plain",
                "mine plain",
            ),
            layout.shape(),
        )
        assertEquals("the playing song is on screen, so it is not counted", 2, layout.hidden["R"])
        assertEquals(1, layout.hidden["S"])
    }

    @Test
    fun `an open group is one panel down to its last row, and two groups in a row are two panels`() {
        val queue = listOf(entry("r1", "R"), entry("r2", "R"), entry("s1", "S"), entry("s2", "S"), entry("mine"))
        val layout = layout(queue, playing = 0)

        assertEquals(
            listOf(
                "${queueGroupHeaderKey("R")} top playing",
                "r1 middle playing",
                "r2 bottom playing",
                "${queueGroupHeaderKey("S")} top",
                "s1 middle",
                "s2 bottom",
                "ungrouped-4 plain",
                "mine plain",
            ),
            layout.shape(),
        )
        assertEquals("nothing is hidden in an open queue", listOf(0, 0), layout.hidden.values.toList())
    }

    @Test
    fun `a group in two runs is two panels, and both say the playing song is in the group`() {
        val queue = listOf(entry("r1", "R"), entry("mine"), entry("r2", "R"), entry("r3", "R"))

        assertEquals(
            listOf(
                "${queueGroupHeaderKey("R")} top playing",
                "r1 bottom playing",
                "ungrouped-1 plain",
                "mine plain",
                "group-2-R top playing",
                "r2 middle playing",
                "r3 bottom playing",
            ),
            layout(queue, playing = 2).shape(),
        )
        val folded = layout(queue, playing = 2, collapsed = setOf("R"))
        assertEquals(
            listOf(
                "${queueGroupHeaderKey("R")} whole playing",
                "ungrouped-1 plain",
                "mine plain",
                "group-2-R top playing",
                "r2 bottom playing",
            ),
            folded.shape(),
        )
        assertEquals(2, folded.hidden["R"])
    }

    @Test
    fun `a run that has lost its header to a drag still has a top of its own`() {
        val queue = listOf(entry("r1", "R"), entry("mine"), entry("r2", "R"), entry("r3", "R"))

        assertEquals(
            listOf("r2 top", "r3 bottom"),
            layout(queue, playing = -1, dragging = true).shape().takeLast(2),
        )
    }

    @Test
    fun `a song in no group has no panel, and playing it marks no group`() {
        val layout = layout(listOf(entry("mine"), entry("r1", "R")), playing = 0)

        assertNull(layout.places["mine"])
        assertFalse(layout.places.getValue("r1").holdsPlaying)
    }

    @Test
    fun `a list with no header rows of its own draws a heading where a run starts`() {
        val places = groupPlaces(listOf("R", "R", null, "S").map { DrawnRow(it) }, playingGroup = "S")

        assertEquals(listOf(true, false, null, true), places.map { it?.first })
        assertEquals(listOf(false, true, null, true), places.map { it?.last })
        val lone = places.last()!!
        assertTrue(lone.asHeading.let { it.heading && it.first && !it.last })
        assertTrue(lone.underHeading.let { !it.heading && !it.first && it.last })
    }

    @Test
    fun `in any queue every panel is closed and hidden plus shown is the whole group`() {
        val random = Random(352)
        repeat(300) { round ->
            val queue = List(random.nextInt(1, 50)) { i -> entry("r$round-$i", listOf(null, "A", "B").random(random)) }
            val collapsed = listOf("A", "B").filter { random.nextBoolean() }.toSet()
            val layout = layout(queue, random.nextInt(-1, queue.size), collapsed, random.nextBoolean())

            var open: String? = null
            layout.rows.forEach { row ->
                val place = layout.places[row.key]
                if (place == null || place.first) assertNull("a panel was left open before ${row.key}", open)
                if (place != null && !place.first) assertEquals("${row.key} joined another group", open, place.groupId)
                open = place?.groupId?.takeUnless { place.last }
            }
            assertNull("the last panel was left open", open)

            listOf("A", "B").forEach { id ->
                val shown = layout.rows.filterIsInstance<QueueRowSpec.Entry>()
                    .count { queue[it.index].group?.id == id }
                assertEquals(queue.count { it.group?.id == id }, shown + (layout.hidden[id] ?: 0))
            }
        }
    }

    @Test
    fun `the log says which group plays and how much of it is hidden`() {
        val queue = listOf(entry("r1", "R"), entry("r2", "R"), entry("mine"))
        val folded = layout(queue, playing = 0, collapsed = setOf("R"))
        val none = layout(queue, playing = 2)

        assertEquals(
            "1 group panel(s), 1 group(s) folded; what is playing is in R, which hides 1",
            panelsInWords(folded.places.values, folded.hidden),
        )
        assertEquals(
            "1 group panel(s), 0 group(s) folded; what is playing is in no group",
            panelsInWords(none.places.values, none.hidden),
        )
    }
}
