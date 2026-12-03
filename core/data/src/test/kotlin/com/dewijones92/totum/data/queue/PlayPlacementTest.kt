package com.dewijones92.totum.data.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayPlacementTest {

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

    private fun queueOf(vararg ids: String, playing: Int = 0) =
        QueueSnapshot(ids.map { QueueEntry(item(it)) }, playing)

    private fun QueueSnapshot.ids() = entries.map { it.item.item.id.value }

    private fun QueueSnapshot.place(placement: PlayPlacement, vararg ids: String, group: QueueGroup? = null) =
        placingRun(placement, ids.map(::item), group)

    private fun QueueSnapshot.playNext(vararg ids: String) = insertingAllNext(ids.map(::item))

    @Test
    fun `now puts the run straight after the playing item`() {
        val queue = queueOf("playing", "x", "y").place(PlayPlacement.NOW, "a", "b", "c")

        assertEquals(listOf("playing", "a", "b", "c", "x", "y"), queue.ids())
        assertEquals(0, queue.currentIndex)
    }

    @Test
    fun `after this one puts the run straight after the playing item when nothing was put next`() {
        val queue = queueOf("playing", "x", "y").place(PlayPlacement.AFTER_CURRENT, "a", "b", "c")

        assertEquals(listOf("playing", "a", "b", "c", "x", "y"), queue.ids())
        assertEquals(0, queue.currentIndex)
    }

    @Test
    fun `end puts the run behind everything queued`() {
        val queue = queueOf("playing", "x", "y").place(PlayPlacement.END, "a", "b", "c")

        assertEquals(listOf("playing", "x", "y", "a", "b", "c"), queue.ids())
        assertEquals(0, queue.currentIndex)
    }

    @Test
    fun `after this one lands behind a play next chain, as one more play next would`() {
        val chained = queueOf("playing", "x", "y").playNext("p1").playNext("p2")

        val queue = chained.place(PlayPlacement.AFTER_CURRENT, "a", "b")

        assertEquals(listOf("playing", "p1", "p2", "a", "b", "x", "y"), queue.ids())
    }

    @Test
    fun `now ignores a play next chain and goes straight after the playing item`() {
        val chained = queueOf("playing", "x", "y").playNext("p1").playNext("p2")

        val queue = chained.place(PlayPlacement.NOW, "a", "b")

        assertEquals(listOf("playing", "a", "b", "p1", "p2", "x", "y"), queue.ids())
    }

    @Test
    fun `end ignores a play next chain`() {
        val chained = queueOf("playing", "x", "y").playNext("p1").playNext("p2")

        val queue = chained.place(PlayPlacement.END, "a", "b")

        assertEquals(listOf("playing", "p1", "p2", "x", "y", "a", "b"), queue.ids())
    }

    @Test
    fun `a play next after an after this one run lands behind that run`() {
        val queue = queueOf("playing", "x")
            .place(PlayPlacement.AFTER_CURRENT, "a", "b")
            .playNext("c")

        assertEquals(listOf("playing", "a", "b", "c", "x"), queue.ids())
    }

    @Test
    fun `two after this one runs stack in the order they were chosen`() {
        val queue = queueOf("playing", "x")
            .place(PlayPlacement.AFTER_CURRENT, "a", "b")
            .place(PlayPlacement.AFTER_CURRENT, "c", "d")

        assertEquals(listOf("playing", "a", "b", "c", "d", "x"), queue.ids())
    }

    @Test
    fun `a shuffled run goes in in the shuffled order it was given`() {
        val shuffled = listOf("c", "a", "d", "b")

        listOf(PlayPlacement.NOW, PlayPlacement.AFTER_CURRENT).forEach { placement ->
            val queue = queueOf("playing", "x").place(placement, *shuffled.toTypedArray())
            assertEquals("$placement", listOf("playing") + shuffled + "x", queue.ids())
        }
        assertEquals(
            listOf("playing", "x") + shuffled,
            queueOf("playing", "x").place(PlayPlacement.END, *shuffled.toTypedArray()).ids(),
        )
    }

    @Test
    fun `with nothing playing now and after this one start from the head and end goes behind`() {
        val idle = queueOf("x", "y", playing = QueueSnapshot.NOTHING_PLAYING)

        assertEquals(listOf("a", "b", "x", "y"), idle.place(PlayPlacement.NOW, "a", "b").ids())
        assertEquals(listOf("a", "b", "x", "y"), idle.place(PlayPlacement.AFTER_CURRENT, "a", "b").ids())
        assertEquals(listOf("x", "y", "a", "b"), idle.place(PlayPlacement.END, "a", "b").ids())
    }

    @Test
    fun `into an empty queue every placement gives the run as it is`() {
        val empty = QueueSnapshot(emptyList(), QueueSnapshot.NOTHING_PLAYING)

        PlayPlacement.entries.forEach { placement ->
            assertEquals("$placement", listOf("a", "b"), empty.place(placement, "a", "b").ids())
        }
    }

    @Test
    fun `an item already queued moves with the run instead of being queued twice`() {
        val queue = queueOf("playing", "x", "y", "z")

        assertEquals(listOf("playing", "y", "a", "x", "z"), queue.place(PlayPlacement.NOW, "y", "a").ids())
        assertEquals(listOf("playing", "y", "a", "x", "z"), queue.place(PlayPlacement.AFTER_CURRENT, "y", "a").ids())
        assertEquals(listOf("playing", "x", "z", "y", "a"), queue.place(PlayPlacement.END, "y", "a").ids())
    }

    @Test
    fun `the playing item inside the run stays where it is`() {
        val queue = queueOf("playing", "x")

        PlayPlacement.entries.forEach { placement ->
            val placed = queue.place(placement, "playing", "a")
            assertEquals("$placement keeps the cursor", 0, placed.currentIndex)
            assertEquals("$placement queues the playing item once", 1, placed.ids().count { it == "playing" })
        }
    }

    @Test
    fun `the group travels with every placement`() {
        val group = QueueGroup("g", "An artist")

        PlayPlacement.entries.forEach { placement ->
            val placed = queueOf("playing", "x").place(placement, "a", "b", group = group)
            assertEquals(
                "$placement",
                listOf("a", "b"),
                placed.entries.filter { it.group == group }.map { it.itemId() }
            )
        }
    }

    @Test
    fun `each placement is one queue mode and back`() {
        assertEquals(QueueMode.PLAY, PlayPlacement.NOW.mode)
        assertEquals(QueueMode.NEXT, PlayPlacement.AFTER_CURRENT.mode)
        assertEquals(QueueMode.END, PlayPlacement.END.mode)
        PlayPlacement.entries.forEach { assertEquals(it, PlayPlacement.of(it.mode)) }
        assertEquals(PlayPlacement.NOW, PlayPlacement.of(QueueMode.REPLACE))
    }

    @Test
    fun `with something playing only now starts the run`() {
        assertEquals(listOf(true, false, false), PlayPlacement.entries.map { it.startsRun(somethingPlaying = true) })
    }

    @Test
    fun `with nothing playing every placement starts the run`() {
        assertEquals(listOf(true, true, true), PlayPlacement.entries.map { it.startsRun(somethingPlaying = false) })
    }

    @Test
    fun `a current item that has not ended is loaded, playing or paused, and nothing else is`() {
        assertEquals(true, PlayPlacement.somethingLoaded(hasCurrentItem = true, currentEnded = false))
        assertEquals(false, PlayPlacement.somethingLoaded(hasCurrentItem = true, currentEnded = true))
        assertEquals(false, PlayPlacement.somethingLoaded(hasCurrentItem = false, currentEnded = false))
        assertEquals(false, PlayPlacement.somethingLoaded(hasCurrentItem = false, currentEnded = true))
    }

    @Test
    fun `the reason names why nothing is loaded`() {
        assertEquals("the queue is empty", PlayPlacement.loadedReason(hasCurrentItem = false, currentEnded = false))
        assertEquals("the current item has ended", PlayPlacement.loadedReason(true, currentEnded = true))
        assertEquals("an item is loaded, playing or paused", PlayPlacement.loadedReason(true, currentEnded = false))
    }

    @Test
    fun `a stored name reads back and anything else is now`() {
        PlayPlacement.entries.forEach { assertEquals(it, PlayPlacement.fromStored(it.name)) }
        assertEquals(PlayPlacement.NOW, PlayPlacement.fromStored(null))
        assertEquals(PlayPlacement.NOW, PlayPlacement.fromStored("SOMETHING_A_NEWER_BUILD_WROTE"))
    }

    private fun QueueEntry.itemId() = item.item.id.value
}
