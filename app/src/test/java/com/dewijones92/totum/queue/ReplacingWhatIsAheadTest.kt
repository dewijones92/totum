package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Test

class ReplacingWhatIsAheadTest {

    private val radio = QueueGroup("radio:x", "Radio · X")

    private fun item(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("music"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.com/$id"),
        ),
        PlayHandle.Podcast(),
    )

    private fun queueOf(playing: Int, vararg ids: String) = QueueSnapshot(
        ids.map { id -> QueueEntry(item(id), radio.takeIf { id.startsWith("r") }) },
        playing,
    )

    private fun QueueSnapshot.ids() = entries.map { it.item.item.id.value }

    @Test
    fun `only the group's songs after the playing one are swapped, where the first of them stood`() {
        val before = queueOf(1, "r1", "r2", "mine", "r3", "r4", "yours")

        val after = before.replacingAhead(radio, listOf(item("n1"), item("n2")))

        assertEquals(listOf("r1", "r2", "mine", "n1", "n2", "yours"), after.ids())
        assertEquals("r2", after.current?.item?.item?.id?.value)
        assertEquals(listOf(null, radio, radio, null), after.entries.drop(2).map { it.group })
    }

    @Test
    fun `a song that was ahead may come back, but one already in the queue is not put in twice`() {
        val before = queueOf(0, "r1", "r2", "r3", "yours")

        val after = before.replacingAhead(radio, listOf(item("r3"), item("r1"), item("yours"), item("n1")))

        assertEquals(listOf("r1", "r3", "n1", "yours"), after.ids())
    }

    @Test
    fun `with nothing new to put in, nothing is taken out`() {
        val before = queueOf(0, "r1", "r2", "r3")

        assertEquals(before, before.replacingAhead(radio, emptyList()))
        assertEquals(before, before.replacingAhead(radio, listOf(item("r1"))))
    }

    @Test
    fun `at the end of the station the new songs join its end`() {
        val after = queueOf(1, "r1", "r2", "yours").replacingAhead(radio, listOf(item("n1")))

        assertEquals(listOf("r1", "r2", "n1", "yours"), after.ids())
    }
}
