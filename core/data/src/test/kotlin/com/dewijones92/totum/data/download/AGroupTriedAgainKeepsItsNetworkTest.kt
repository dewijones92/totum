package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class AGroupTriedAgainKeepsItsNetworkTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private fun item(id: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("torrent"),
        title = id,
        publishedAt = null,
        duration = null,
    ).asPlayable()

    @Test
    fun `on mobile data only the file asked for by hand starts, and the others wait for Wi-Fi`() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val network = ControllableConnectivity()
        var full = true
        val strategy = DownloadStrategy { _, target, _ ->
            flowOf(
                if (full) DownloadState.Failed("No space left on device") else DownloadState.Downloaded(target.path),
            )
        }
        val manager = DefaultDownloadManager(
            temp.root,
            InMemoryDownloadStore(),
            strategy,
            scope,
            connectivity = network,
            automaticMayUse = { !it.metered },
            clockMs = { testScheduler.currentTime },
        )
        val asked = mapOf(
            "tapped" to DownloadOrigin.HAND,
            "queued" to DownloadOrigin.AUTOMATIC,
            "trip" to DownloadOrigin.WIFI_ONLY,
        )
        asked.forEach { (id, origin) -> withDownloadOrigin(origin) { manager.download(item(id)) } }
        runCurrent()
        assertEquals(3, manager.observeDownloads().first().values.count { it is DownloadState.Failed })

        full = false
        network.comeBack(metered = true)
        manager.retryMany(asked.keys.map(::MediaItemId))
        runCurrent()

        val onMobileData = manager.observeDownloads().first()
        assertTrue(onMobileData[MediaItemId("tapped")] is DownloadState.Downloaded)
        listOf("queued", "trip").forEach {
            val state = onMobileData[MediaItemId(it)] as DownloadState.Downloading
            assertTrue("$it is ${state.phase}", state.phase is DownloadPhase.WaitingForWifi)
        }

        network.comeBack(metered = false)
        advanceTimeBy(LONGER_THAN_A_CONNECTION_SETTLES_MS)

        assertEquals(3, manager.observeDownloads().first().values.count { it is DownloadState.Downloaded })
        scope.cancel()
    }

    private companion object {
        const val LONGER_THAN_A_CONNECTION_SETTLES_MS = 3_000L
    }
}
