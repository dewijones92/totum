package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AHandTapKeepsItsOwnOriginTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private val item = MediaItem(
        id = MediaItemId("ep-1"),
        sourceId = SourceId("feed"),
        title = "An episode",
        publishedAt = null,
        duration = null,
    ).asPlayable()

    private object NeverFinishes : DownloadStrategy {
        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> = flow {
            emit(DownloadState.Downloading(0, 1_000))
            awaitCancellation()
        }
    }

    private class SlowToAnswer(private val inner: DownloadStore) : DownloadStore by inner {
        val answer = CompletableDeferred<Unit>()

        override suspend fun get(id: MediaItemId): DownloadState {
            answer.await()
            return inner.get(id)
        }
    }

    @Test
    fun `a hand tap that lands beside a Wi-Fi only copy of the same item is still a hand tap`() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val store = SlowToAnswer(InMemoryDownloadStore())
        val manager = DefaultDownloadManager(temp.root, store, NeverFinishes, scope)
        val id = item.item.id

        launch { manager.download(item) }
        runCurrent()
        launch { withDownloadOrigin(DownloadOrigin.WIFI_ONLY) { manager.download(item) } }
        runCurrent()
        store.answer.complete(Unit)
        runCurrent()

        assertEquals(DownloadOrigin.HAND, DownloadNotes(File(temp.root, "download-notes.txt")).originOf(id))
        scope.cancel()
    }

    @Test
    fun `a Wi-Fi only copy that lands beside a hand tap of the same item keeps its own origin`() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val store = SlowToAnswer(InMemoryDownloadStore())
        val manager = DefaultDownloadManager(temp.root, store, NeverFinishes, scope)
        val id = item.item.id

        launch { withDownloadOrigin(DownloadOrigin.WIFI_ONLY) { manager.download(item) } }
        runCurrent()
        launch { manager.download(item) }
        runCurrent()
        store.answer.complete(Unit)
        runCurrent()

        assertEquals(DownloadOrigin.WIFI_ONLY, DownloadNotes(File(temp.root, "download-notes.txt")).originOf(id))
        scope.cancel()
    }
}
