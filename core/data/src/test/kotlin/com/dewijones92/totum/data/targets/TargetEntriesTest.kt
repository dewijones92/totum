package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.fake.ids
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class TargetEntriesTest {

    private fun video(id: String) = PlayableItem(
        MediaItem(MediaItemId(id), SourceId("c"), "Bluey $id", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
    )

    @Test
    fun `a queue with a group travels to the speaker and back unchanged`() {
        val bluey = QueueGroup("shuffle:bluey", "🔀 Bluey")
        val snapshot = QueueSnapshot(
            listOf(QueueEntry(video("aaaaaaaaaaa"), bluey), QueueEntry(video("bbbbbbbbbbb"))),
            1
        )
        val back = snapshot.toTargetEntries().toSnapshot(1)
        assertEquals(
            snapshot.entries.map { it.item.item.id to it.group },
            back.entries.map { it.item.item.id to it.group }
        )
        assertEquals(1, back.currentIndex)
        assertEquals(
            PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=aaaaaaaaaaa")),
            back.entries[0].item.handle
        )
    }

    private fun rows(vararg ids: String) = ids.map { QueueEntry(video(it)).toTargetEntry() }

    private fun unreadable(id: String) =
        rows(id).single().let { it.copy(item = it.item.copy(playbackType = "SOMETHING_NEW")) }

    @Test
    fun `a row that cannot be read is left out and the playing item stays the playing item`() {
        val snapshot = (listOf(unreadable("aaaaaaaaaaa")) + rows("bbbbbbbbbbb", "ccccccccccc")).toSnapshot(1)

        assertEquals("bbbbbbbbbbb", snapshot.current?.item?.item?.id?.value)
        assertEquals(0, snapshot.currentIndex)
    }

    @Test
    fun `when the playing row itself cannot be read, nothing else is shown as playing`() {
        val snapshot = (listOf(unreadable("aaaaaaaaaaa")) + rows("bbbbbbbbbbb")).toSnapshot(0)

        assertEquals(QueueSnapshot.NOTHING_PLAYING, snapshot.currentIndex)
    }

    @Test
    fun `an item held twice is one row, and the place on its second copy is the place on the first`() {
        val snapshot = rows("aaaaaaaaaaa", "bbbbbbbbbbb", "aaaaaaaaaaa", "ccccccccccc").toSnapshot(2)

        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc"), snapshot.ids())
        assertEquals(0, snapshot.currentIndex)
    }

    @Test
    fun `when a row was added travels with it`() {
        val added = Instant.ofEpochMilli(1_700_000_000_123)
        val entry = QueueEntry(video("aaaaaaaaaaa"), addedAt = added)

        assertEquals(added, entry.toTargetEntry().toQueueEntry()?.addedAt)
    }
}
