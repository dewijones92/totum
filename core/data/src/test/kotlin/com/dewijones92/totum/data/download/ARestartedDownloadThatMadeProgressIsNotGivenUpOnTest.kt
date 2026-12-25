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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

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

    private fun managerOn(
        strategy: DownloadStrategy,
        scope: CoroutineScope,
        connectivity: Connectivity = Connectivity.ALWAYS_ONLINE,
    ) = DefaultDownloadManager(
        tempFolder.root,
        store,
        strategy,
        scope,
        connectivity = connectivity,
        automaticMayUse = { !it.metered },
        clockMs = { 0L },
    )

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

    @Test
    fun `a whole film whose joining ends the app every time is given up on after two restarts`() = runTest {
        val joins = Attempts(
            listOf(
                DownloadState.Downloading(0, null),
                DownloadState.Downloading(900, 900),
                DownloadState.Downloading(60, 60),
            ),
        )
        store.put(item.asPlayable(), DownloadState.Downloading(0, null), audioOnly = true)

        repeat(RUNS) {
            val app = appStart()
            managerOn(joins, app)
            runCurrent()
            app.cancel()
        }

        assertEquals(2, joins.starts)
        assertTrue("${store.get(item.id)}", store.get(item.id) is DownloadState.Failed)
    }

    @Test
    fun `sound that moves after a picture that was whole survives any number of app stops`() = runTest {
        val sound = Attempts(
            listOf(
                DownloadState.Downloading(0, null),
                DownloadState.Downloading(900, 900),
                DownloadState.Downloading(10, 60),
                DownloadState.Downloading(40, 60),
            ),
        )
        store.put(item.asPlayable(), DownloadState.Downloading(0, null), audioOnly = true)

        repeat(RUNS) {
            val app = appStart()
            managerOn(sound, app)
            runCurrent()
            app.cancel()
        }

        assertEquals(RUNS, sound.starts)
        assertTrue("${store.get(item.id)}", store.get(item.id) !is DownloadState.Failed)
    }

    @Test
    fun `a download that never got leave to start is never given up on, and then lands`() = runTest {
        val stuck = Attempts(listOf(DownloadState.Downloading(40, 1_000)))
        val onMobileData = ControllableConnectivity(Signal(online = true, metered = true))
        DownloadNotes(File(tempFolder.root, "download-notes.txt")).origin(item.id, DownloadOrigin.AUTOMATIC)
        store.put(item.asPlayable(), DownloadState.Downloading(0, null), audioOnly = true)

        repeat(RUNS) {
            val app = appStart()
            managerOn(stuck, app, onMobileData)
            runCurrent()
            app.cancel()
        }

        assertEquals("it waited for Wi-Fi every time", 0, stuck.starts)
        assertTrue("${store.get(item.id)}", store.get(item.id) is DownloadState.Downloading)

        val app = appStart()
        val lands = DownloadStrategy { _, target, _ -> flowOf(DownloadState.Downloaded(target.absolutePath, true)) }
        managerOn(lands, app)
        runCurrent()
        app.cancel()

        assertTrue("${store.get(item.id)}", store.get(item.id) is DownloadState.Downloaded)
    }

    @Test
    fun `giving one up is told, also to somebody who begins to listen a moment later`() = runTest {
        val stuck = Attempts(listOf(DownloadState.Downloading(40, 1_000)))
        store.put(item.asPlayable(), DownloadState.Downloading(0, null), audioOnly = true)
        repeat(2) {
            val app = appStart()
            managerOn(stuck, app)
            runCurrent()
            app.cancel()
        }

        val app = appStart()
        val manager = managerOn(stuck, app)
        runCurrent()
        val told = mutableListOf<DownloadEvent>()
        backgroundScope.launch { manager.events().collect { told += it } }
        runCurrent()
        app.cancel()

        assertEquals(listOf(item.id), told.map { it.item.id })
        assertTrue("$told", told.single().state is DownloadState.Failed)
    }

    @Test
    fun `Retry after it was given up has its fresh starts again`() = runTest {
        val stuck = Attempts(listOf(DownloadState.Downloading(40, 1_000)))
        store.put(item.asPlayable(), DownloadState.Downloading(0, null), audioOnly = true)
        repeat(2) {
            val app = appStart()
            managerOn(stuck, app)
            runCurrent()
            app.cancel()
        }
        val app = appStart()
        val manager = managerOn(stuck, app)
        runCurrent()
        manager.retry(item.id)
        runCurrent()
        app.cancel()
        val before = stuck.starts

        val next = appStart()
        managerOn(stuck, next)
        runCurrent()
        next.cancel()

        assertEquals(before + 1, stuck.starts)
    }

    private companion object {
        const val RUNS = 5
    }
}
