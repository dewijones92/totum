package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DefaultDownloadManager
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A download that fails is tried again by itself, and by ONE mechanism: the download manager's.
 *
 * Dewi, on report 0.1.390: *"downloading delayed????"* — the racquet podcast 403'd at 20:58:31 and
 * the attempt that worked came six seconds later only because he happened to reorder the queue.
 * The queue downloader once had its own retry loop to fix that, beside the manager's; on a train
 * with no signal (0.1.1026, 3 Dec 2026) the two multiplied into "retry 2/4 · in 0 seconds" and
 * then a red failure. The loop is gone: these tests run the real manager under the real queue
 * downloader and count what each of them asks for.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AFailedDownloadIsTriedAgainTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val queue = MutableStateFlow(QueueSnapshot())

    private val forbidden =
        "Network(detail=ERROR: unable to download video data: HTTP Error 403: Forbidden)"

    private class Counted(val real: DownloadManager) : DownloadManager by real {
        var asks = 0

        override suspend fun download(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?) {
            asks++
            real.download(item, audioOnly, maxHeight)
        }
    }

    private class Script(
        private val failFirst: Int,
        private val reason: String,
        private val failing: Set<String>? = null,
    ) {
        val attempts = mutableMapOf<String, Int>()

        val strategy = DownloadStrategy { item, target, _ ->
            val id = item.item.id.value
            val used = (attempts[id] ?: 0) + 1
            attempts[id] = used
            if (used <= failFirst && (failing == null || id in failing)) {
                flowOf(DownloadState.Downloading(1_700, 4_000), DownloadState.Failed(reason))
            } else {
                flowOf(DownloadState.Downloaded(target.absolutePath))
            }
        }
    }

    private fun entry(id: String) = QueueEntry(
        PlayableItem(
            MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("feed"),
                title = id,
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://example.test/$id.mp3"),
            ),
            PlayHandle.Podcast(),
        ),
    )

    private fun TestScope.manager(script: Script) = Counted(
        DefaultDownloadManager(
            temp.newFolder(),
            JsonDownloadStore(temp.newFile()),
            script.strategy,
            CoroutineScope(dispatcher),
            clockMs = { testScheduler.currentTime },
        ),
    )

    private fun downloader(downloads: DownloadManager, maxParallel: Int = 3) = QueueAutoDownloader(
        queue = queue,
        downloads = downloads,
        scope = CoroutineScope(dispatcher),
        isEnabled = { true },
        isAllowedOnThisNetwork = { true },
        maxParallel = maxParallel,
        settleTimeoutMs = SETTLE_MS,
    )

    @Test
    fun `a transient failure is retried by the manager alone, without the queue changing`() = runTest(dispatcher) {
        val script = Script(failFirst = 1, reason = forbidden)
        val downloads = manager(script)
        downloader(downloads).start()

        queue.value = QueueSnapshot(listOf(entry("tennis")))
        advanceUntilIdle()

        assertEquals("one retry, made by the manager", 2, script.attempts["tennis"])
        assertEquals("the queue downloader asks once and leaves the retrying to the manager", 1, downloads.asks)
    }

    @Test
    fun `after the retry it is downloaded`() = runTest(dispatcher) {
        val script = Script(failFirst = 1, reason = forbidden)
        val downloads = manager(script)
        downloader(downloads).start()

        queue.value = QueueSnapshot(listOf(entry("tennis")))
        advanceUntilIdle()

        val state = downloads.observeDownloads().first()[MediaItemId("tennis")]
        assertTrue("expected a finished download, got $state", state is DownloadState.Downloaded)
    }

    @Test
    fun `a success is not followed by another attempt`() = runTest(dispatcher) {
        val script = Script(failFirst = 0, reason = forbidden)
        val downloads = manager(script)
        downloader(downloads).start()

        queue.value = QueueSnapshot(listOf(entry("tennis")))
        advanceUntilIdle()

        assertEquals(1, script.attempts["tennis"])
        assertEquals(1, downloads.asks)
    }

    @Test
    fun `a permanent failure is not retried`() = runTest(dispatcher) {
        val script = Script(
            failFirst = Int.MAX_VALUE,
            reason = "ERROR: [youtube] x: Join this channel to get access to members-only content",
        )
        val downloads = manager(script)
        downloader(downloads).start()

        queue.value = QueueSnapshot(listOf(entry("members")))
        advanceUntilIdle()

        assertEquals(1, script.attempts["members"])
        assertTrue(downloads.observeDownloads().first()[MediaItemId("members")] is DownloadState.Failed)
    }

    @Test
    fun `a paused download does not hold its lane, so the rest of the queue is fetched`() = runTest(dispatcher) {
        val script = Script(failFirst = 1, reason = "Read timed out", failing = setOf("tennis"))
        val downloads = manager(script)
        downloader(downloads, maxParallel = 1).start()

        queue.value = QueueSnapshot(listOf(entry("tennis"), entry("next")))
        advanceTimeBy(1_000)
        runCurrent()

        val states = downloads.observeDownloads().first()
        assertTrue(
            "tennis should be paused, not failed: ${states[MediaItemId("tennis")]}",
            (states[MediaItemId("tennis")] as DownloadState.Downloading).phase is DownloadPhase.RetryingIn,
        )
        assertTrue(
            "next should not wait behind the pause: ${states[MediaItemId("next")]}",
            states[MediaItemId("next")] is DownloadState.Downloaded,
        )
    }

    private companion object {
        const val SETTLE_MS = 10 * 60_000L
    }
}
