package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ManyWaitingDownloadsShareOneWatchTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val store = InMemoryDownloadStore()

    private fun media(n: Int) = MediaItem(
        id = MediaItemId("ep-$n"),
        sourceId = SourceId("feed-1"),
        title = "Episode $n",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/$n.mp3"),
    )

    private fun TestScope.manager(strategy: DownloadStrategy, connectivity: Connectivity) = DefaultDownloadManager(
        tempFolder.root,
        store,
        strategy,
        backgroundScope,
        connectivity = connectivity,
        clockMs = { testScheduler.currentTime },
    )

    private val lands = DownloadStrategy { _, target, _ -> flowOf(DownloadState.Downloaded(target.absolutePath)) }

    @Test
    fun `150 downloads waiting for signal open one watch between them, however long they wait`() = runTest {
        val offline = CountingConnectivity(Signal(online = false, metered = true))
        val manager = manager(lands, offline)
        val items = (1..WAITING).map(::media)

        items.forEach {
            manager.markAutomatic(it.id)
            manager.download(it)
        }
        runCurrent()
        advanceTimeBy(FIVE_MINUTES_MS)
        runCurrent()

        val waiting = items.count {
            (manager.observe(it.id).first() as? DownloadState.Downloading)?.phase is DownloadPhase.WaitingForSignal
        }
        assertEquals("every one of them must be waiting for signal", WAITING, waiting)
        assertTrue(
            "the system allows about 100 network callbacks per app; ${offline.peakOpen} were open at once " +
                "(${offline.opened} opened in all) for $WAITING waiting downloads",
            offline.peakOpen <= 1,
        )
    }

    @Test
    fun `all of them go on when the signal returns`() = runTest {
        val connectivity = CountingConnectivity(Signal(online = false, metered = true))
        val manager = manager(lands, connectivity)
        val items = (1..WAITING).map(::media)
        items.forEach {
            manager.markAutomatic(it.id)
            manager.download(it)
        }
        runCurrent()

        connectivity.comeBack()
        advanceTimeBy(SETTLE_MS)
        runCurrent()

        assertEquals(WAITING, items.count { store.get(it.id) is DownloadState.Downloaded })
    }

    private companion object {
        const val WAITING = 150
        const val FIVE_MINUTES_MS = 5 * 60_000L
        const val SETTLE_MS = 10_000L
    }
}
