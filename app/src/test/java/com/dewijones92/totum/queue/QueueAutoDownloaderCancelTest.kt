package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueueAutoDownloaderCancelTest {

    private val dispatcher = StandardTestDispatcher()
    private val downloads = FakeDownloadManager()
    private val queue = MutableStateFlow(QueueSnapshot())

    private fun playable(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun entry(id: String) = QueueEntry(playable(id))

    private fun downloader() = QueueAutoDownloader(
        queue = queue,
        downloads = downloads,
        scope = CoroutineScope(dispatcher),
        isEnabled = { true },
        isAllowedOnThisNetwork = { true },
    )

    private suspend fun runningThenCancelled(id: String) {
        downloads.setDownloading(MediaItemId(id), 10, 1_000)
        downloads.cancel(MediaItemId(id))
    }

    @Test
    fun `an item you cancelled is not asked for again by the next pass`() = runTest(dispatcher) {
        runningThenCancelled("a")
        downloader().start()

        queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
        advanceUntilIdle()
        queue.value = QueueSnapshot(listOf(entry("a"), entry("b"), entry("c")))
        advanceUntilIdle()

        assertEquals(listOf("b", "c"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `a tap on Download afterwards fetches it, and the pass then leaves it be`() = runTest(dispatcher) {
        runningThenCancelled("a")
        downloader().start()
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()
        assertTrue(downloads.requested.isEmpty())

        downloads.download(playable("a"), audioOnly = true)
        advanceUntilIdle()
        downloads.delete(MediaItemId("a"))
        queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
        advanceUntilIdle()

        assertEquals(listOf("a", "a", "b"), downloads.requested.map { it.first.value })
        assertTrue(downloads.cancelledByUser.value.isEmpty())
    }

    @Test
    fun `leaving the queue forgets the cancel, so a later re-add is fetched as usual`() = runTest(dispatcher) {
        runningThenCancelled("a")
        downloader().start()
        queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
        advanceUntilIdle()

        queue.value = QueueSnapshot(listOf(entry("b")))
        advanceUntilIdle()
        assertTrue(downloads.cancelledByUser.value.isEmpty())

        queue.value = QueueSnapshot(listOf(entry("b"), entry("a")))
        advanceUntilIdle()

        assertEquals(listOf("b", "a"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `an empty queue, which is what the app starts with, forgets nothing`() = runTest(dispatcher) {
        runningThenCancelled("a")
        downloader().start()

        queue.value = QueueSnapshot(emptyList())
        advanceUntilIdle()
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()

        assertEquals(setOf(MediaItemId("a")), downloads.cancelledByUser.value)
        assertTrue(downloads.requested.isEmpty())
    }

    @Test
    fun `the reason is logged once for the item, naming that you cancelled it`() = runTest(dispatcher) {
        runningThenCancelled("a")
        val lines = mutableListOf<String>()
        val previous = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> if ("you cancelled" in message) lines += message }
        try {
            downloader().start()
            queue.value = QueueSnapshot(listOf(entry("a")))
            advanceUntilIdle()
            queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
            advanceUntilIdle()
        } finally {
            Diag.sink = previous
        }

        assertEquals(lines.toString(), 1, lines.size)
        assertTrue(lines.single(), "\"a\"" in lines.single())
    }

    @Test
    fun `a queue of nearly six thousand with most of it cancelled fetches only the rest`() = runTest(dispatcher) {
        val all = (1..SCALE).map { "item$it" }
        val wanted = listOf("item7", "item2500", "item$SCALE")
        (all - wanted.toSet()).forEach { runningThenCancelled(it) }
        downloader().start()

        queue.value = QueueSnapshot(all.map(::entry))
        advanceUntilIdle()

        assertEquals(wanted, downloads.requested.map { it.first.value })
    }

    private companion object {
        const val SCALE = 5_857
    }
}
