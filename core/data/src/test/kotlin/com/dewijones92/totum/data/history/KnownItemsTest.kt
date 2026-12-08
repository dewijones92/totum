package com.dewijones92.totum.data.history

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.placeholderTitleFor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

class KnownItemsTest {

    private val tv = PlayedOn("lg-tv", "LG TV")

    private fun id(value: String) = MediaItemId(value)

    private fun watch(value: String) = PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$value"))

    private fun phoneCopy(value: String = "abcdefghijk") = PlayableItem(
        MediaItem(
            id(value),
            SourceId("chan"),
            "Wimbledon 2024 final highlights",
            publishedAt = null,
            duration = 12.minutes,
            author = "Tennis Channel",
            thumbnailUrl = HttpUrl.of("https://i.ytimg.com/vi/$value/hq.jpg"),
        ),
        watch(value),
    )

    private fun bareCopy(value: String = "abcdefghijk") = PlayableItem(
        MediaItem(id(value), SourceId("chan"), placeholderTitleFor(id(value)), publishedAt = null, duration = null),
        watch(value),
    )

    private fun phoneKnows(copy: PlayableItem) = KnownItems { asked -> copy.takeIf { it.item.id == asked } }

    @Test
    fun `a known item recorded from a bare Pi copy keeps its title, thumbnail, author and duration`() = runTest {
        val recorded = phoneKnows(phoneCopy()).recordedAs(bareCopy(), tv)

        assertEquals("Wimbledon 2024 final highlights", recorded.item.title)
        assertEquals(HttpUrl.of("https://i.ytimg.com/vi/abcdefghijk/hq.jpg"), recorded.item.thumbnailUrl)
        assertEquals("Tennis Channel", recorded.item.author)
        assertEquals(12.minutes, recorded.item.duration)
    }

    @Test
    fun `an unknown item is recorded exactly as the Pi sent it`() = runTest {
        val sent = bareCopy("zzzzzzzzzzz")

        val recorded = phoneKnows(phoneCopy()).recordedAs(sent, tv)

        assertSame(sent, recorded)
    }

    @Test
    fun `with nothing wired the item is recorded as the Pi sent it`() = runTest {
        val sent = bareCopy()

        assertSame(sent, KnownItems.NONE.recordedAs(sent, tv))
    }

    @Test
    fun `a gap in what the phone knows is filled from the Pi's copy, and what the phone knows is never replaced`() =
        runTest {
            val phone = phoneCopy().let { it.copy(item = it.item.copy(thumbnailUrl = null, author = "Phone's name")) }
            val pi = phoneCopy().let {
                it.copy(
                    item = it.item.copy(author = "Pi's name", title = "A different title", viewsText = "1.2M views")
                )
            }

            val recorded = phoneKnows(phone).recordedAs(pi, tv)

            assertEquals("the phone's title stands", "Wimbledon 2024 final highlights", recorded.item.title)
            assertEquals("the phone's author stands", "Phone's name", recorded.item.author)
            assertEquals("a gap is filled from the Pi", pi.item.thumbnailUrl, recorded.item.thumbnailUrl)
            assertEquals("a gap is filled from the Pi", "1.2M views", recorded.item.viewsText)
        }

    @Test
    fun `a placeholder title the phone wears is replaced by the Pi's real one`() = runTest {
        val pi = phoneCopy()

        val recorded = phoneKnows(bareCopy()).recordedAs(pi, tv)

        assertEquals("Wimbledon 2024 final highlights", recorded.item.title)
    }

    @Test
    fun `a lookup that fails records the item as the Pi sent it`() = runTest {
        val sent = bareCopy()

        val recorded = KnownItems { error("the store is locked") }.recordedAs(sent, tv)

        assertSame(sent, recorded)
    }

    @Test
    fun `in order, each source fills what the earlier ones lack`() = runTest {
        val queued = phoneCopy().let { it.copy(item = it.item.copy(duration = null, thumbnailUrl = null)) }
        val downloaded = phoneCopy().let { it.copy(item = it.item.copy(author = null, title = "Older title")) }
        val combined = KnownItems.inOrder(phoneKnows(queued), phoneKnows(downloaded), KnownItems.NONE)

        val found = combined.find(id("abcdefghijk"))!!

        assertEquals("the first source's title stands", "Wimbledon 2024 final highlights", found.item.title)
        assertEquals(12.minutes, found.item.duration)
        assertEquals(HttpUrl.of("https://i.ytimg.com/vi/abcdefghijk/hq.jpg"), found.item.thumbnailUrl)
        assertEquals("Tennis Channel", found.item.author)
        assertNull(combined.find(id("nothere0000")))
    }

    @Test
    fun `the queue, the downloads and History each answer for the ids they hold`() = runTest {
        val queued = phoneCopy("queued00000")
        val downloaded = phoneCopy("loaded00000")
        val played = phoneCopy("played00000")
        val manager = FakeDownloadManager().also { it.download(downloaded, audioOnly = false, maxHeight = null) }
        val history = InMemoryPlayHistoryStore().also { it.record(played) }
        val snapshot = QueueSnapshot(entries = listOf(QueueEntry(queued)))

        assertEquals(queued, KnownItems.inQueue { snapshot }.find(id("queued00000")))
        assertEquals(downloaded, KnownItems.downloaded(manager).find(id("loaded00000")))
        assertEquals(played, KnownItems.inHistory(history).find(id("played00000")))
        assertNull(KnownItems.inQueue { snapshot }.find(id("played00000")))
        assertEquals(1, history.observe().first().size)
    }
}
