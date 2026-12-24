package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class AFailedStoreWriteDoesNotLoseADownloadTest {

    @get:Rule
    val folder: TemporaryFolder = TemporaryFolder()

    private val item = MediaItem(
        id = MediaItemId("ep-1"),
        sourceId = SourceId("feed-1"),
        title = "Episode",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/ep1.mp3"),
    )

    private val kept = InMemoryDownloadStore()

    private val store = FullDisk(kept)

    private fun TestScope.serverScope() = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job())

    private fun manager(scope: CoroutineScope, strategy: DownloadStrategy) =
        DefaultDownloadManager(folder.root, store, strategy, scope)

    private val lands = DownloadStrategy { _, target, _ ->
        flow {
            emit(DownloadState.Downloading(1, 100))
            emit(DownloadState.Downloaded(target.absolutePath))
        }
    }

    @Test
    fun `a progress write that throws is skipped, the download lands and a sibling job survives`() = runTest {
        val server = serverScope()
        val sibling = server.launch { awaitCancellation() }
        store.refuse = { state -> state is DownloadState.Downloading && state.downloadedBytes > 0 }

        manager(server, lands).download(item)
        runCurrent()

        assertTrue("got ${kept.get(item.id)}", kept.get(item.id) is DownloadState.Downloaded)
        assertEquals("the write really was refused", 1, store.refused)
        assertTrue("another job of the same server was stopped", sibling.isActive)
        assertTrue(server.isActive)
        server.coroutineContext[Job]?.cancel()
    }

    @Test
    fun `a finish that cannot be written is written again until it is, and the row is not left downloading`() =
        runTest {
            val server = serverScope()
            val sibling = server.launch { awaitCancellation() }
            store.refuse = { state -> state is DownloadState.Downloaded && store.refused < 2 }

            manager(server, lands).download(item)
            runCurrent()
            assertTrue("not written yet: ${kept.get(item.id)}", kept.get(item.id) is DownloadState.Downloading)

            advanceTimeBy(WRITE_WAITS_MS.take(2).sum() + 1)

            assertEquals(2, store.refused)
            assertTrue("got ${kept.get(item.id)}", kept.get(item.id) is DownloadState.Downloaded)
            assertTrue(sibling.isActive)
            server.coroutineContext[Job]?.cancel()
        }

    @Test
    fun `a failure that cannot be written is written again, so the row can be asked for again`() = runTest {
        val server = serverScope()
        store.refuse = { state -> state is DownloadState.Failed && store.refused < 1 }

        manager(server) { _, _, _ -> flowOf(DownloadState.Failed("No space left on device")) }.download(item)
        runCurrent()
        assertTrue("got ${kept.get(item.id)}", kept.get(item.id) is DownloadState.Downloading)

        advanceTimeBy(WRITE_WAITS_MS.first() + 1)

        assertTrue("got ${kept.get(item.id)}", kept.get(item.id) is DownloadState.Failed)
        assertTrue(server.isActive)
        server.coroutineContext[Job]?.cancel()
    }

    @Test
    fun `start-up recovery outlives a store that cannot be written at first`() = runTest {
        val server = serverScope()
        val sibling = server.launch { awaitCancellation() }
        kept.put(item.asPlayable(), DownloadState.Downloading(0, null), audioOnly = false)
        store.refuse = { store.refused < 1 }

        manager(server, lands)
        advanceTimeBy(WRITE_WAITS_MS.sum())

        assertEquals(1, store.refused)
        assertTrue("got ${kept.get(item.id)}", kept.get(item.id) is DownloadState.Downloaded)
        assertTrue(sibling.isActive)
        server.coroutineContext[Job]?.cancel()
    }

    @Test
    fun `a download deleted while its recovery waits for room does not come back`() = runTest {
        val server = serverScope()
        var fetched = 0
        kept.put(item.asPlayable(), DownloadState.Downloading(0, null), audioOnly = false)
        store.refuse = { true }
        val manager = manager(server) { _, target, _ ->
            fetched++
            flowOf(DownloadState.Downloaded(target.absolutePath))
        }
        runCurrent()
        assertTrue("recovery really was waiting", store.refused > 0)

        manager.delete(item.id)
        store.refuse = { false }
        advanceTimeBy(WRITE_WAITS_MS.sum() * 2)

        assertEquals(0, fetched)
        assertEquals(DownloadState.NotDownloaded, kept.get(item.id))
        assertTrue(server.isActive)
        server.coroutineContext[Job]?.cancel()
    }

    private class FullDisk(private val inner: DownloadStore) : DownloadStore by inner {
        var refuse: (DownloadState) -> Boolean = { false }
        var refused = 0
            private set

        override suspend fun put(item: PlayableItem, state: DownloadState, audioOnly: Boolean) {
            if (refuse(state)) {
                refused++
                throw IOException("the disk is full")
            }
            inner.put(item, state, audioOnly)
        }
    }
}
