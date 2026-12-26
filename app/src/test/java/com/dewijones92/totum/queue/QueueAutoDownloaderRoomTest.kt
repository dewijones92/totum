package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.BYTES_PER_GB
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
class QueueAutoDownloaderRoomTest {

    private val dispatcher = StandardTestDispatcher()
    private val downloads = FakeDownloadManager()
    private val queue = MutableStateFlow(QueueSnapshot())
    private val gb = BYTES_PER_GB
    private var free: Long? = 5 * gb

    private fun entry(id: String) = QueueEntry(
        PlayableItem(
            MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("feed"),
                title = id,
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
            ),
            PlayHandle.Podcast(),
        ),
    )

    private fun downloader(window: MutableStateFlow<FetchWindow>? = null, maxParallel: Int = 3) = QueueAutoDownloader(
        queue = queue,
        downloads = downloads,
        scope = CoroutineScope(dispatcher),
        isEnabled = { true },
        isAllowedOnThisNetwork = { true },
        fetchWindow = window ?: kotlinx.coroutines.flow.flowOf(null),
        room = { DownloadRoom(free) },
        maxParallel = maxParallel,
    )

    private inline fun lines(block: () -> Unit): List<String> {
        val said = mutableListOf<String>()
        val previous = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "download") said += message }
        try {
            block()
        } finally {
            Diag.sink = previous
        }
        return said
    }

    @Test
    fun `nothing is fetched while free space is under the floor, and the line says the numbers`() =
        runTest(dispatcher) {
            free = (1.4 * gb).toLong()

            val said = lines {
                downloader().start()
                queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
                advanceUntilIdle()
            }

            assertTrue(downloads.requested.isEmpty())
            val line = said.single { "not fetching" in it }
            assertTrue(line, "paused for space: 1.4\u00A0GB free, needs 2\u00A0GB" in line)
            assertTrue(line, "free=1.4\u00A0GB (1400000000 bytes) floor=2\u00A0GB (2000000000 bytes)" in line)
        }

    @Test
    fun `at exactly the floor automatic downloads run`() = runTest(dispatcher) {
        free = 2 * gb
        downloader().start()
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()

        assertEquals(listOf("a"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `free space that cannot be read does not hold the queue`() = runTest(dispatcher) {
        free = null
        downloader().start()
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()

        assertEquals(listOf("a"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `when room comes back the same window flow starts the pass`() = runTest(dispatcher) {
        free = 1 * gb
        val window = MutableStateFlow(FetchWindow(enabled = true, wifiOnly = false, metered = false, roomShort = true))
        val said = lines {
            downloader(window).start()
            queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
            advanceUntilIdle()
            assertTrue(downloads.requested.isEmpty())

            free = 6 * gb
            window.value = window.value.copy(roomShort = false)
            advanceUntilIdle()
        }

        assertEquals(listOf("a", "b"), downloads.requested.map { it.first.value })
        assertTrue(said.toString(), said.any { "fetching became allowed: free space came back over the floor" in it })
        assertTrue(said.toString(), said.any { "fetching is allowed again" in it })
    }

    @Test
    fun `space running out part-way through a queue stops the next fetch, not the one running`() =
        runTest(dispatcher) {
            val shrinking = QueueAutoDownloader(
                queue = queue,
                downloads = downloads,
                scope = CoroutineScope(dispatcher),
                isEnabled = { true },
                isAllowedOnThisNetwork = { true },
                room = { DownloadRoom(if (downloads.requested.isEmpty()) 5 * gb else 1 * gb) },
                maxParallel = 1,
            )
            shrinking.start()
            queue.value = QueueSnapshot(listOf(entry("a"), entry("b"), entry("c")))
            advanceUntilIdle()

            assertEquals(listOf("a"), downloads.requested.map { it.first.value })
        }

    @Test
    fun `a pass says the free space and the floor it ran with`() = runTest(dispatcher) {
        free = 5 * gb
        val said = lines {
            downloader().start()
            queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
            advanceUntilIdle()
        }

        val over = said.single { it.startsWith("pass over") }
        val done = said.single { it.startsWith("pass done") }
        assertTrue(over, "free=5\u00A0GB (5000000000 bytes) floor=2\u00A0GB" in over)
        assertTrue(done, "free=5\u00A0GB (5000000000 bytes) floor=2\u00A0GB" in done)
    }
}
