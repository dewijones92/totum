package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Collections
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SharedMetadataRepairLengthTest {
    private fun withoutALength(n: Int): PlayableItem {
        val id = MediaItemId("video-%05d".format(n))
        val link = HttpUrl.of("https://www.youtube.com/watch?v=${id.value}")
        return PlayableItem(
            MediaItem(
                id,
                SourceId("ytfeed"),
                "Video $n",
                publishedAt = Instant.parse("2026-11-23T12:00:00Z"),
                duration = null,
                mediaUrl = link,
                viewsText = "1K views",
            ),
            PlayHandle.Video(link),
        )
    }

    private inline fun <T> capturingMetadataLines(body: (List<String>) -> T): T {
        val lines = Collections.synchronizedList(mutableListOf<String>())
        val previous = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "metadata") lines += message }
        try {
            return body(lines)
        } finally {
            Diag.sink = previous
        }
    }

    @Test
    fun `a queued row with a date and views but no length learns its length from the same seam`() = runTest {
        val row = withoutALength(1)
        val learned = mutableListOf<MediaItem>()
        val asked = mutableListOf<String>()
        capturingMetadataLines { lines ->
            SharedMetadataRepair(
                MutableStateFlow(QueueSnapshot(entries = listOf(QueueEntry(row)), currentIndex = 0)),
                FakeDownloadManager(),
                { error("a title is known, so nothing is resolved") },
                learned::add,
                {},
                backgroundScope,
                io = EmptyCoroutineContext,
                lengthOf = {
                    asked += it.item.id.value
                    25.minutes
                },
            ).start()
            runCurrent()

            assertEquals(listOf("video-00001"), asked)
            assertEquals(listOf(25.minutes), learned.map { it.duration })
            assertTrue(lines.toString(), lines.any { it.startsWith("pass:") && "length" in it })
        }
    }

    @Test
    fun `a queued row that says shorts in its title is a short once its length says so too`() = runTest {
        val row = withoutALength(1).let { it.copy(item = it.item.copy(title = "Tin boat #shorts")) }
        val learned = mutableListOf<MediaItem>()
        SharedMetadataRepair(
            MutableStateFlow(QueueSnapshot(entries = listOf(QueueEntry(row)), currentIndex = 0)),
            FakeDownloadManager(),
            { null },
            learned::add,
            {},
            backgroundScope,
            io = EmptyCoroutineContext,
            lengthOf = { 40.seconds },
        ).start()
        runCurrent()

        assertEquals(listOf(MediaContentKind.SHORT), learned.map { it.contentKind })
    }

    @Test
    fun `a length is asked only near what is playing and of running downloads, never of the whole queue`() = runTest {
        val rows = (0 until 5_857).map { withoutALength(it) }
        val running = withoutALength(9_000)
        val downloads = FakeDownloadManager()
        downloads.know(running)
        downloads.setDownloading(running.item.id, 10, 100)
        val asked = mutableListOf<String>()
        SharedMetadataRepair(
            MutableStateFlow(QueueSnapshot(entries = rows.map { QueueEntry(it) }, currentIndex = 3_000)),
            downloads,
            { null },
            {},
            {},
            backgroundScope,
            io = EmptyCoroutineContext,
            lengthOf = {
                asked += it.item.id.value
                10.minutes
            },
        ).start()
        runCurrent()
        advanceTimeBy(10_000)
        runCurrent()

        val near = (2_995..3_030).map { "video-%05d".format(it) }.toSet()
        assertEquals(near + "video-09000", asked.toSet())
    }

    @Test
    fun `a length that cannot be learned now is retried later, not given up at once`() = runTest {
        val row = withoutALength(1)
        var calls = 0
        SharedMetadataRepair(
            MutableStateFlow(QueueSnapshot(entries = listOf(QueueEntry(row)), currentIndex = 0)),
            FakeDownloadManager(),
            { null },
            {},
            {},
            backgroundScope,
            io = EmptyCoroutineContext,
            now = { currentTime },
            lengthOf = {
                calls++
                if (calls < 2) null else 7.minutes
            },
        ).start()
        runCurrent()
        assertEquals(1, calls)
        advanceTimeBy(60_000)
        runCurrent()

        assertEquals(2, calls)
    }
}
