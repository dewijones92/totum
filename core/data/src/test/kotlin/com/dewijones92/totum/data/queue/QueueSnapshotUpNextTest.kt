package com.dewijones92.totum.data.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueSnapshotUpNextTest {

    private fun entry(id: String) = QueueEntry(
        PlayableItem(
            MediaItem(
                MediaItemId(id),
                SourceId("s"),
                id,
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://x.test/$id.mp3"),
            ),
            PlayHandle.Podcast(),
        ),
    )

    private class CountingList(private val rows: List<QueueEntry>) : AbstractList<QueueEntry>() {
        var reads = 0
        override val size: Int get() = rows.size
        override fun get(index: Int): QueueEntry = rows[index].also { reads++ }
    }

    private val rows = listOf("a", "b", "c", "d", "e").map(::entry)

    private fun ids(list: List<QueueEntry>) = list.map { it.item.item.id.value }

    @Test
    fun `up next is what follows the playing entry`() {
        assertEquals(listOf("c", "d", "e"), ids(QueueSnapshot(rows, 1).upNext))
        assertEquals(emptyList<String>(), ids(QueueSnapshot(rows, 4).upNext))
    }

    @Test
    fun `with nothing playing and no place the whole queue is up next`() {
        assertEquals(listOf("a", "b", "c", "d", "e"), ids(QueueSnapshot(rows).upNext))
    }

    @Test
    fun `after an excursion up next follows the remembered place`() {
        val snapshot = QueueSnapshot(rows, QueueSnapshot.NOTHING_PLAYING, anchor = MediaItemId("b"))

        assertEquals(listOf("c", "d", "e"), ids(snapshot.upNext))
    }

    @Test
    fun `a remembered place that is no longer queued gives the whole queue`() {
        val snapshot = QueueSnapshot(rows, QueueSnapshot.NOTHING_PLAYING, anchor = MediaItemId("gone"))

        assertEquals(5, snapshot.upNext.size)
    }

    @Test
    fun `asking for up next copies nothing, so asking on every redraw of a six thousand row queue costs nothing`() {
        val counting = CountingList((0 until 6_700).map { entry("i$it") })
        val snapshot = QueueSnapshot(counting, 10)

        val upNext = snapshot.upNext
        val size = upNext.size

        assertEquals(6_689, size)
        assertEquals("rows read just to ask for the list", 0, counting.reads)
        assertEquals("i11", upNext.first().item.item.id.value)
    }
}
