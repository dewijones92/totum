package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StreamTee
import com.dewijones92.totum.domain.TeeOutcome
import com.dewijones92.totum.domain.TeeProgress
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
import java.io.File

class ACopyOfAStreamKeepsToItsNetworkTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val store = InMemoryDownloadStore()
    private val connectivity = ControllableConnectivity(Signal(online = true, metered = false))
    private var onItsOwn = 0

    private val item = MediaItem(
        id = MediaItemId("ep-1"),
        sourceId = SourceId("feed-1"),
        title = "Episode",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/ep-1.mp3"),
    )

    private inner class TenPartStream(leavesWifiAt: IntRange, private val breaksThere: Boolean = false) : StreamTee {
        private val leavesAt = leavesWifiAt.toMutableSet()
        private var offered = true
        var held = 0
        var onMobileData = 0

        override fun canTee(itemId: String) = offered

        override suspend fun complete(
            itemId: String,
            target: File,
            mayFetch: () -> Boolean,
            progress: TeeProgress,
        ): TeeOutcome {
            while (held < PARTS) {
                if (leavesAt.remove(held)) {
                    connectivity.comeBack(metered = true)
                    offered = !breaksThere
                }
                if (!offered) return TeeOutcome.Failed("the connection broke")
                if (!mayFetch()) return TeeOutcome.NotOnThisNetwork(held.toLong(), PARTS.toLong())
                held++
                if (connectivity.now().metered) onMobileData++
                progress.held(held.toLong(), PARTS.toLong(), behindThePlayer = false)
            }
            return TeeOutcome.Completed(PARTS.toLong(), PARTS.toLong(), PARTS.toLong())
        }
    }

    private fun TestScope.manager(tee: StreamTee) = DefaultDownloadManager(
        tempFolder.root,
        store,
        TeeDownloadStrategy(
            fallback = DownloadStrategy { _, target, _ ->
                onItsOwn++
                flowOf(DownloadState.Downloaded(target.absolutePath, audioOnly = true))
            },
            tee = tee,
        ),
        backgroundScope,
        connectivity = connectivity,
        automaticMayUse = { !it.metered },
        clockMs = { testScheduler.currentTime },
    )

    private suspend fun DefaultDownloadManager.start(origin: DownloadOrigin) =
        withDownloadOrigin(origin) { download(item, audioOnly = true) }

    private suspend fun DefaultDownloadManager.phase(): DownloadPhase? =
        (observe(item.id).first() as? DownloadState.Downloading)?.phase

    @Test
    fun `an automatic copy that leaves Wi-Fi half way waits for it, then fetches only the rest`() = runTest {
        val stream = TenPartStream(leavesWifiAt = 4..4)
        val manager = manager(stream)

        manager.start(DownloadOrigin.AUTOMATIC)
        advanceTimeBy(HALF_AN_HOUR_MS)
        runCurrent()

        assertEquals("nothing crosses mobile data", 0, stream.onMobileData)
        assertEquals(4, stream.held)
        assertTrue("it says so: ${manager.phase()}", manager.phase() is DownloadPhase.WaitingForWifi)

        connectivity.comeBack(metered = false)
        advanceTimeBy(RESUME_MS)
        runCurrent()

        assertEquals(PARTS, stream.held)
        assertEquals(0, onItsOwn)
        assertTrue(store.get(item.id) is DownloadState.Downloaded)
    }

    @Test
    fun `leaving Wi-Fi again and again does not use up the download's tries`() = runTest {
        val stream = TenPartStream(leavesWifiAt = 1..TIMES_AWAY)
        val manager = manager(stream)

        manager.start(DownloadOrigin.WIFI_ONLY)
        repeat(TIMES_AWAY) { time ->
            advanceTimeBy(RESUME_MS)
            runCurrent()
            assertEquals(time + 1, stream.held)
            assertTrue("time ${time + 1}: ${manager.phase()}", manager.phase() is DownloadPhase.WaitingForWifi)
            connectivity.comeBack(metered = false)
        }
        advanceTimeBy(RESUME_MS)
        runCurrent()

        assertTrue(store.get(item.id) is DownloadState.Downloaded)
        assertEquals(0, stream.onMobileData)
    }

    @Test
    fun `a copy that breaks as Wi-Fi goes does not start its own download on mobile data`() = runTest {
        val manager = manager(TenPartStream(leavesWifiAt = 4..4, breaksThere = true))

        manager.start(DownloadOrigin.AUTOMATIC)
        advanceTimeBy(HALF_AN_HOUR_MS)
        runCurrent()

        assertEquals(0, onItsOwn)
        assertTrue(manager.phase() is DownloadPhase.WaitingForWifi)

        connectivity.comeBack(metered = false)
        advanceTimeBy(RESUME_MS)
        runCurrent()

        assertEquals(1, onItsOwn)
        assertTrue(store.get(item.id) is DownloadState.Downloaded)
    }

    @Test
    fun `a copy the person asked for goes on over mobile data`() = runTest {
        val stream = TenPartStream(leavesWifiAt = 4..4)
        val manager = manager(stream)

        manager.start(DownloadOrigin.HAND)
        runCurrent()

        assertEquals(6, stream.onMobileData)
        assertTrue(store.get(item.id) is DownloadState.Downloaded)
    }

    private companion object {
        const val PARTS = 10
        const val TIMES_AWAY = 7
        const val RESUME_MS = 5_000L
        const val HALF_AN_HOUR_MS = 30 * 60_000L
    }
}
