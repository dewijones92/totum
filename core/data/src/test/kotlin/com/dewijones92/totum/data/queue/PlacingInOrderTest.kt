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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlacingInOrderTest {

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

    private fun QueueSnapshot.inOrder(vararg ids: String) =
        placingInOrder(ids.map(::MediaItemId), "this phone")

    @Test
    fun `the numbered items go straight after the playing item, in the order given, and it keeps playing`() {
        val queue = queueOf("playing", "a", "b", "c", "d", "e", playing = 0)

        val placed = queue.inOrder("d", "b", "e")

        assertEquals(listOf("playing", "d", "b", "e", "a", "c"), placed.snapshot.ids())
        assertEquals(0, placed.snapshot.currentIndex)
        assertEquals(listOf("d", "b", "e"), placed.placed.map { it.value })
    }

    @Test
    fun `with nothing playing and no place the numbered items go to the very top`() {
        val queue = queueOf("a", "b", "c", "d")

        val placed = queue.inOrder("c", "a")

        assertEquals(listOf("c", "a", "b", "d"), placed.snapshot.ids())
        assertEquals(-1, placed.snapshot.currentIndex)
        assertTrue(logged.toString(), logged.any { "at the top" in it })
    }

    @Test
    fun `the playing item in the middle stays there and items above it that are numbered move below it`() {
        val queue = queueOf("done1", "done2", "playing", "a", "b", playing = 2)

        val placed = queue.inOrder("b", "done1")

        assertEquals(listOf("done2", "playing", "b", "done1", "a"), placed.snapshot.ids())
        assertEquals("playing", placed.snapshot.current?.item?.item?.id?.value)
        assertEquals(1, placed.snapshot.currentIndex)
    }

    @Test
    fun `numbered items that already sit at the front are only reordered`() {
        val queue = queueOf("playing", "a", "b", "c", "d", playing = 0)

        val placed = queue.inOrder("c", "b", "a")

        assertEquals(listOf("playing", "c", "b", "a", "d"), placed.snapshot.ids())
    }

    @Test
    fun `a numbered item that is the playing item stays put and the rest follow it in order`() {
        val queue = queueOf("a", "playing", "b", "c", playing = 1)

        val placed = queue.inOrder("c", "playing", "a")

        assertEquals(listOf("playing", "c", "a", "b"), placed.snapshot.ids())
        assertEquals(0, placed.snapshot.currentIndex)
        assertEquals(listOf("c", "a"), placed.placed.map { it.value })
        val line = logged.single { "put in order" in it }
        assertTrue(line, "playing (the place itself, which stays where it is)" in line)
    }

    @Test
    fun `ids that are no longer in the queue are skipped and named in the log`() {
        val queue = queueOf("playing", "a", "b", playing = 0)

        val placed = queue.inOrder("b", "gone", "a")

        assertEquals(listOf("playing", "b", "a"), placed.snapshot.ids())
        assertEquals(listOf("b", "a"), placed.placed.map { it.value })
        val line = logged.single { "put in order" in it }
        assertTrue(line, "gone (no longer in the queue)" in line)
        assertTrue(line, "placed 2 of 3 numbered" in line)
    }

    @Test
    fun `an id numbered twice is placed once, at its first number`() {
        val queue = queueOf("playing", "a", "b", "c", playing = 0)

        val placed = queue.inOrder("c", "a", "c")

        assertEquals(listOf("playing", "c", "a", "b"), placed.snapshot.ids())
        assertTrue(logged.toString(), logged.any { "c (numbered twice)" in it })
    }

    @Test
    fun `nothing numbered or nothing found leaves the queue exactly as it was`() {
        val queue = queueOf("playing", "a", playing = 0)

        assertEquals(queue, queue.placingInOrder(emptyList(), "this phone").snapshot)
        assertEquals(queue, queue.inOrder("gone", "playing").snapshot)
    }

    @Test
    fun `after a peek the remembered place is the one the numbered items follow, and it is not moved`() {
        val queue = queueOf("a", "b", "peeked", "c", "d", anchor = "peeked")

        val placed = queue.inOrder("d", "a", "peeked")

        assertEquals(listOf("b", "peeked", "d", "a", "c"), placed.snapshot.ids())
        assertEquals(MediaItemId("peeked"), placed.snapshot.anchor)
        assertEquals(1, placed.snapshot.place)
        assertTrue(logged.toString(), logged.any { "after the remembered place peeked" in it })
    }

    @Test
    fun `groups and when each entry was added are kept, and the play-next chain starts again`() {
        val album = QueueGroup("album", "Album")
        val stamped = java.time.Instant.ofEpochSecond(5)
        val base = QueueSnapshot(
            listOf(
                QueueEntry(item("playing")),
                QueueEntry(item("t1"), album, stamped),
                QueueEntry(item("t2"), album),
                QueueEntry(item("x")),
            ),
            currentIndex = 0,
            nextStack = NextStack(MediaItemId("t1"), MediaItemId("playing")),
        )

        val placed = base.inOrder("x", "t2")

        assertEquals(listOf("playing", "x", "t2", "t1"), placed.snapshot.ids())
        assertEquals(album, placed.snapshot.entries[2].group)
        assertEquals(stamped, placed.snapshot.entries[3].addedAt)
        assertNull(placed.snapshot.nextStack)
    }

    @Test
    fun `one line says the queue, how many, where, the new first ids and their old positions`() {
        val queue = queueOf("playing", "a", "b", "c", "d", playing = 0)

        queue.inOrder("d", "b")

        val line = logged.single { "put in order" in it }
        assertTrue(line, line.startsWith("dewidebug put in order on this phone: placed 2 of 2 numbered, "))
        assertTrue(line, "after the playing item playing" in line)
        assertTrue(line, "newFirst=d, b" in line)
        assertTrue(line, "oldPositions=d=#4, b=#2" in line)
    }

    @Test
    fun `restoring an order puts every entry back and the playing one keeps playing`() {
        val before = queueOf("done", "playing", "a", "b", "c", playing = 1)
        val order = before.ids().map(::MediaItemId)

        val placed = before.inOrder("c", "done", "a").snapshot
        val restored = placed.restoringOrder(order, "this phone")

        assertEquals(before.ids(), restored.ids())
        assertEquals(1, restored.currentIndex)
        assertEquals("playing", restored.current?.item?.item?.id?.value)
    }

    @Test
    fun `restoring an order keeps what was added since at the end and skips what has gone`() {
        val before = queueOf("playing", "a", "b", playing = 0)
        val order = before.ids().map(::MediaItemId)
        val placed = before.inOrder("b").snapshot
        val later = placed.copy(
            entries = placed.entries.filterNot { it.item.item.id.value == "a" } + QueueEntry(item("late")),
        )

        val restored = later.restoringOrder(order, "this phone")

        assertEquals(listOf("playing", "b", "late"), restored.ids())
    }
}
