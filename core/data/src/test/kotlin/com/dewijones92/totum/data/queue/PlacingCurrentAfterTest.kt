package com.dewijones92.totum.data.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlacingCurrentAfterTest {

    private val logged = mutableListOf<String>()
    private var previous: Diag.Sink? = null

    @Before
    fun capture() {
        previous = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
    }

    @After
    fun restore() {
        Diag.sink = previous ?: Diag.Sink { _, _, _, _ -> }
    }

    private fun item(id: String) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("s"),
            id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun queueOf(vararg ids: String, playing: Int = -1, anchor: String? = null) =
        QueueSnapshot(ids.map { QueueEntry(item(it)) }, playing, anchor?.let(::MediaItemId))

    private fun QueueSnapshot.ids() = entries.map { it.item.item.id.value }

    private fun QueueSnapshot.after(id: String) = placingCurrentAfter(MediaItemId(id), "the phone")

    @Test
    fun `a row above the playing item puts the playing item straight after that row`() {
        val placed = queueOf("a", "x", "b", "y", playing = 2).after("a")

        assertTrue(placed.why, placed.moved)
        assertEquals(listOf("a", "b", "x", "y"), placed.snapshot.ids())
        assertEquals(1, placed.snapshot.currentIndex)
    }

    @Test
    fun `a row below the playing item puts the playing item straight after that row`() {
        val placed = queueOf("b", "x", "a", "y", playing = 0).after("a")

        assertTrue(placed.why, placed.moved)
        assertEquals(listOf("x", "a", "b", "y"), placed.snapshot.ids())
        assertEquals(2, placed.snapshot.currentIndex)
    }

    @Test
    fun `the last row in the queue takes the playing item to the very end`() {
        val placed = queueOf("b", "x", "y", playing = 0).after("y")

        assertEquals(listOf("x", "y", "b"), placed.snapshot.ids())
        assertEquals(2, placed.snapshot.currentIndex)
    }

    @Test
    fun `the playing item is still the same entry and the cursor still points at it`() {
        val queue = queueOf("a", "x", "b", "y", playing = 2)
        val playing = queue.current

        val placed = queue.after("a").snapshot

        assertSame(playing, placed.current)
        assertEquals("b", placed.current?.item?.item?.id?.value)
    }

    @Test
    fun `a row already straight above the playing item changes nothing and says so`() {
        val queue = queueOf("a", "b", "x", playing = 1)

        val placed = queue.after("a")

        assertFalse(placed.moved)
        assertSame(queue, placed.snapshot)
        assertTrue(placed.why, placed.why.contains("already"))
    }

    @Test
    fun `the playing item cannot be put after itself`() {
        val queue = queueOf("a", "b", playing = 0)

        val placed = queue.after("a")

        assertFalse(placed.moved)
        assertSame(queue, placed.snapshot)
    }

    @Test
    fun `with nothing playing there is nothing to place, even when a place is remembered`() {
        val queue = queueOf("a", "b", "c", playing = -1, anchor = "b")

        val placed = queue.after("c")

        assertFalse(placed.moved)
        assertSame(queue, placed.snapshot)
        assertTrue(placed.why, placed.why.contains("nothing is playing"))
    }

    @Test
    fun `a row that has left the queue changes nothing`() {
        val queue = queueOf("a", "b", playing = 0)

        val placed = queue.after("gone")

        assertFalse(placed.moved)
        assertSame(queue, placed.snapshot)
        assertTrue(placed.why, placed.why.contains("no longer queued"))
    }

    @Test
    fun `the playing item keeps its group and splits the run it leaves, as a drag does`() {
        val album = QueueGroup("g", "Album")
        val queue = QueueSnapshot(
            listOf(
                QueueEntry(item("g1"), album),
                QueueEntry(item("g2"), album),
                QueueEntry(item("g3"), album),
                QueueEntry(item("z")),
            ),
            currentIndex = 1,
        )

        val placed = queue.after("z").snapshot

        assertEquals(listOf("g1", "g3", "z", "g2"), placed.ids())
        assertEquals(listOf("g", "g", null, "g"), placed.entries.map { it.group?.id })
        assertEquals(3, placed.currentIndex)
    }

    @Test
    fun `a play next chain that stays ahead of the playing item carries on`() {
        val queue = queueOf("z", "a", "p", "x", playing = 2)
            .insertingAllNext(listOf(item("n1"), item("n2")))

        val placed = queue.after("z").snapshot
        val carried = placed.insertingAllNext(listOf(item("n3")))

        assertEquals(listOf("z", "p", "a", "n1", "n2", "n3", "x"), carried.ids())
    }

    @Test
    fun `a play next after the playing item was put behind its chain goes straight after the playing item`() {
        val queue = queueOf("p", "x", "y", playing = 0)
            .insertingAllNext(listOf(item("n1")))

        val placed = queue.after("y").snapshot
        val carried = placed.insertingAllNext(listOf(item("n2")))

        assertEquals(listOf("n1", "x", "y", "p", "n2"), carried.ids())
    }

    @Test
    fun `the log names the item, both positions, the anchor and the reason`() {
        queueOf("a", "x", "b", "y", playing = 2).after("a")

        val line = logged.single { it.contains("dewidebug current placed after") }
        assertTrue(line, line.contains("b #2 -> #1"))
        assertTrue(line, line.contains("after a (#0)"))
        assertTrue(line, line.contains("the phone"))
        assertTrue(line, line.contains("size=4"))
    }

    @Test
    fun `a refusal is logged with its reason`() {
        queueOf("a", "b", playing = 0).after("a")

        val line = logged.single { it.contains("dewidebug current not placed after") }
        assertTrue(line, line.contains("the playing item itself"))
    }
}
