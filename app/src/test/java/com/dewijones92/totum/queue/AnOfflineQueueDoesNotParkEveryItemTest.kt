package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.Connectivity
import com.dewijones92.totum.data.download.DefaultDownloadManager
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.download.Signal
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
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
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class AnOfflineQueueDoesNotParkEveryItemTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val queue = MutableStateFlow(QueueSnapshot())

    private class WatchedConnectivity(initial: Signal) : Connectivity {
        private val signal = MutableStateFlow(initial)
        private val open = AtomicInteger()
        var peakOpen = 0
            private set

        fun comeBack() {
            signal.value = Signal(online = true, metered = false)
        }

        override fun now(): Signal = signal.value

        override fun changes(): Flow<Signal> = signal
            .onStart { peakOpen = maxOf(peakOpen, open.incrementAndGet()) }
            .onCompletion { open.decrementAndGet() }
    }

    private class Counted(val real: DownloadManager) : DownloadManager by real {
        var asks = 0

        override suspend fun download(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?) {
            asks++
            real.download(item, audioOnly, maxHeight)
        }
    }

    private fun entry(n: Int) = QueueEntry(
        PlayableItem(
            MediaItem(
                id = MediaItemId("ep-$n"),
                sourceId = SourceId("feed"),
                title = "Episode $n",
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://example.test/$n.mp3"),
            ),
            PlayHandle.Podcast(),
        ),
    )

    private fun video(n: Int) = entry(n).item.let { episode ->
        QueueEntry(
            PlayableItem(
                episode.item.copy(id = MediaItemId("video-$n"), mediaUrl = null),
                PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$n")),
            ),
        )
    }

    private val lands = DownloadStrategy { _, target, _ -> flowOf(DownloadState.Downloaded(target.absolutePath)) }

    private val timesOut = DownloadStrategy { _, _, _ ->
        flowOf(DownloadState.Downloading(1_700, 4_000), DownloadState.Failed("Read timed out"))
    }

    private fun TestScope.tellingToWait(whom: (PlayableItem) -> Boolean) = DownloadStrategy { item, target, _ ->
        val askAgainAtMs = testScheduler.currentTime + THIRTY_MINUTES_MS
        flowOf(
            if (whom(item)) {
                DownloadState.Failed("backing off after a bot check", askAgainAtMs = askAgainAtMs)
            } else {
                DownloadState.Downloaded(target.absolutePath)
            },
        )
    }

    private suspend fun DownloadManager.landed(kind: String) = observeDownloads().first()
        .count { (id, state) -> id.value.startsWith(kind) && state is DownloadState.Downloaded }

    private fun TestScope.manager(strategy: DownloadStrategy, connectivity: Connectivity) = Counted(
        DefaultDownloadManager(
            temp.newFolder(),
            JsonDownloadStore(temp.newFile()),
            strategy,
            backgroundScope,
            connectivity = connectivity,
            clockMs = { testScheduler.currentTime },
        ),
    )

    private fun TestScope.downloader(downloads: DownloadManager, maxParked: Int = 8) = QueueAutoDownloader(
        queue = queue,
        downloads = downloads,
        scope = backgroundScope,
        isEnabled = { true },
        isAllowedOnThisNetwork = { true },
        maxParallel = LANES,
        maxParked = maxParked,
    )

    private fun fill() {
        queue.value = QueueSnapshot((1..QUEUED).map(::entry))
    }

    @Test
    fun `with no signal the walker holds a lane per waiting item and does not park the whole queue`() =
        runTest(dispatcher) {
            val connectivity = WatchedConnectivity(Signal(online = false, metered = true))
            val downloads = manager(lands, connectivity)
            downloader(downloads).start()

            fill()
            runCurrent()
            advanceTimeBy(THIRTY_MINUTES_MS)
            runCurrent()

            assertEquals(
                "offline, only one item per lane may be parked behind the missing signal, not all $QUEUED",
                LANES,
                downloads.asks,
            )
            assertTrue(
                "the system allows about 100 network callbacks per app; ${connectivity.peakOpen} were open at once",
                connectivity.peakOpen <= 1,
            )
        }

    @Test
    fun `when the signal returns the whole queue is fetched`() = runTest(dispatcher) {
        val connectivity = WatchedConnectivity(Signal(online = false, metered = true))
        val downloads = manager(lands, connectivity)
        downloader(downloads).start()
        fill()
        runCurrent()
        advanceTimeBy(THIRTY_MINUTES_MS)

        connectivity.comeBack()
        advanceTimeBy(TEN_MINUTES_MS)
        advanceUntilIdle()

        val states = downloads.observeDownloads().first()
        assertEquals(QUEUED, states.values.count { it is DownloadState.Downloaded })
    }

    @Test
    fun `a link failing everywhere parks only a few retries, not the whole queue`() = runTest(dispatcher) {
        val downloads = manager(timesOut, Connectivity.ALWAYS_ONLINE)
        downloader(downloads, maxParked = PARKED).start()

        fill()
        runCurrent()
        advanceTimeBy(THIRTY_SECONDS_MS)
        runCurrent()

        val retrying = downloads.observeDownloads().first().values
            .count { it is DownloadState.Downloading && it.phase is DownloadPhase.RetryingIn }
        assertTrue("at most $PARKED + $LANES may be retrying, but $retrying are of $QUEUED", retrying <= PARKED + LANES)
        assertTrue(
            "it must not start more than that, but asked for ${downloads.asks}",
            downloads.asks <= PARKED + LANES
        )
    }

    @Test
    fun `videos YouTube asks us to wait for do not hold up the podcasts behind them, and land when it is over`() =
        runTest(dispatcher) {
            val overAt = 6 * 60 * 60_000L
            val downloads = manager(
                tellingToWait { item -> item.handle is PlayHandle.Video && testScheduler.currentTime < overAt },
                Connectivity.ALWAYS_ONLINE,
            )
            downloader(downloads, maxParked = PARKED).start()

            queue.value = QueueSnapshot((1..VIDEOS).map(::video) + (1..PODCASTS).map(::entry))
            runCurrent()
            advanceTimeBy(THIRTY_SECONDS_MS)
            runCurrent()

            assertEquals("every podcast behind the videos", PODCASTS, downloads.landed("ep-"))

            advanceTimeBy(overAt - THIRTY_MINUTES_MS)
            val waiting = downloads.observeDownloads().first().values.count { it.wasToldToWait }
            assertTrue(
                "a few videos wait, and one more each hour, not $waiting of $VIDEOS",
                waiting <= PARKED + LANES + overAt / ONE_HOUR_MS,
            )

            advanceTimeBy(3 * THIRTY_MINUTES_MS)
            assertEquals("every video, once YouTube serves us again", VIDEOS, downloads.landed("video-"))
        }

    @Test
    fun `videos no route can fetch do not hold up the videos behind them that the signed-in route still brings`() =
        runTest(dispatcher) {
            val hopeless = (1..HOPELESS).map { video(it).item.item.id }.toSet()
            val downloads = manager(tellingToWait { it.item.id in hopeless }, Connectivity.ALWAYS_ONLINE)
            downloader(downloads, maxParked = PARKED).start()

            queue.value = QueueSnapshot((1..VIDEOS).map(::video))
            runCurrent()
            advanceTimeBy(THIRTY_SECONDS_MS)
            assertEquals("the first ones all have to wait", 0, downloads.landed("video-"))

            advanceTimeBy(5 * ONE_HOUR_MS)

            assertEquals(VIDEOS - HOPELESS, downloads.landed("video-"))
        }

    @Test
    fun `a video still downloading when the last allowed one starts to wait opens the queue as it lands`() =
        runTest(dispatcher) {
            val hopeless = (1..PARKED).map { video(it).item.item.id }.toSet()
            val takesLong = video(PARKED + 1).item.item.id
            val waitsLast = video(PARKED).item.item.id
            val waits = tellingToWait { it.item.id in hopeless }
            val downloads = manager(
                DownloadStrategy { item, target, audioOnly ->
                    waits.download(item, target, audioOnly).onStart {
                        when (item.item.id) {
                            takesLong -> delay(TEN_MINUTES_MS)
                            waitsLast -> delay(THIRTY_SECONDS_MS)
                            else -> Unit
                        }
                    }
                },
                Connectivity.ALWAYS_ONLINE,
            )
            downloader(downloads, maxParked = PARKED).start()

            queue.value = QueueSnapshot((1..PARKED + 1).map(::video))
            runCurrent()
            advanceTimeBy(2 * THIRTY_SECONDS_MS)
            val states = downloads.observeDownloads().first()
            assertEquals("all allowed ones wait", PARKED, states.values.count { it.wasToldToWait })
            queue.value = QueueSnapshot((1..VIDEOS).map(::video))
            advanceTimeBy(TEN_MINUTES_MS / 2)
            assertEquals("nothing further is asked for yet", 0, downloads.landed("video-"))

            advanceTimeBy(TEN_MINUTES_MS)

            assertEquals(VIDEOS - PARKED, downloads.landed("video-"))
        }

    @Test
    fun `an item that is saved as it plays keeps its lane, as one that is received does`() = runTest(dispatcher) {
        val asItPlays = DownloadStrategy { _, _, _ ->
            flow {
                emit(DownloadState.Downloading(1_700, 4_000, DownloadPhase.BehindThePlayer))
                awaitCancellation()
            }
        }
        val downloads = manager(asItPlays, Connectivity.ALWAYS_ONLINE)
        downloader(downloads).start()

        fill()
        runCurrent()
        advanceTimeBy(THIRTY_SECONDS_MS)
        runCurrent()

        assertEquals("no lane takes it for a pause and goes on to the next item", LANES, downloads.asks)
    }

    private companion object {
        const val QUEUED = 150
        const val LANES = 3
        const val PARKED = 5
        const val VIDEOS = 40
        const val HOPELESS = 8
        const val PODCASTS = 20
        const val ONE_HOUR_MS = 60 * 60_000L
        const val THIRTY_MINUTES_MS = 30 * 60_000L
        const val TEN_MINUTES_MS = 10 * 60_000L
        const val THIRTY_SECONDS_MS = 30_000L
    }
}
