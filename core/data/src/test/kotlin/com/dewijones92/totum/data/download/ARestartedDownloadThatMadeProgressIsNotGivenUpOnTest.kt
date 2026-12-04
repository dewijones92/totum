package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ARestartedDownloadThatMadeProgressIsNotGivenUpOnTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val item = MediaItem(
        id = MediaItemId("ep-1"),
        sourceId = SourceId("feed-1"),
        title = "A long episode",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/ep1.mp3"),
    )

    private val store = InMemoryDownloadStore()

    private class Attempts(private val emissions: List<DownloadState>) : DownloadStrategy {
        var starts = 0
            private set

        override fun download(
            item: com.dewijones92.totum.domain.PlayableItem,
            target: java.io.File,
            audioOnly: Boolean,
        ): Flow<DownloadState> = flow {
            starts++
            emissions.forEach { emit(it) }
            awaitCancellation()
        }
    }

    private fun TestScope.appStart() = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job())

    private fun managerOn(strategy: DownloadStrategy, scope: CoroutineScope) =
        DefaultDownloadManager(tempFolder.root, store, strategy, scope, clockMs = { 0L })

    @Test
    fun `a download that moves bytes on every run survives any number of app stops`() = runTest {
        val grows = Attempts(listOf(DownloadState.Downloading(10, 1_000), DownloadState.Downloading(500, 1_000)))
        store.put(item.asPlayable(), DownloadState.Downloading(0, null), audioOnly = true)

        repeat(RUNS) { run ->
            val app = appStart()
            managerOn(grows, app)
            runCurrent()
            assertEquals(
                "run ${run + 1}: it moved bytes before the app stopped, so it is started again, not given up on",
                run + 1,
                grows.starts,
            )
            app.cancel()
        }

        val last = store.get(item.id)
        assertTrue("it must still be going on, not Failed: $last", last !is DownloadState.Failed)
    }

    @Test
    fun `a download that never gets past the same byte is still given up on after two restarts`() = runTest {
        val stuck = Attempts(listOf(DownloadState.Downloading(40, 1_000)))
        store.put(item.asPlayable(), DownloadState.Downloading(0, null), audioOnly = true)

        repeat(RUNS) {
            val app = appStart()
            managerOn(stuck, app)
            runCurrent()
            app.cancel()
        }

        assertEquals("started again twice, and then left for Retry", 2, stuck.starts)
        assertTrue(store.get(item.id) is DownloadState.Failed)
    }

    private companion object {
        const val RUNS = 5
    }
}
