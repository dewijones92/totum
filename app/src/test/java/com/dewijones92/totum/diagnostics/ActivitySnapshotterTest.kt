package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.Busy
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ActivitySnapshotterTest {

    private val downloads = FakeDownloadManager()
    private val controller = FakePlaybackController()

    @Before
    fun reset() = Breadcrumbs.clear()

    @After
    fun tidy() = Breadcrumbs.clear()

    private fun snapshots() = Breadcrumbs.snapshot().filter { it.tag == "snapshot" }

    /** An idle app in the background must not spend the retention window on nothing. */
    @Test
    fun `an idle app records nothing`() = runTest {
        val queue = PlaybackQueue(controller, launcher(), backgroundScope)
        ActivitySnapshotter(controller, downloads, queue, backgroundScope, INTERVAL).start()

        advanceTimeBy(INTERVAL * 5)

        assertEquals(emptyList<String>(), snapshots().map { it.message })
    }

    @Test
    fun `an hour of looking opens the downloads table once, where it used to be once a look`() = runTest {
        var opened = 0
        val counted = object : DownloadManager by downloads {
            override fun observeDownloads() = downloads.observeDownloads().onStart { opened++ }
        }
        val queue = PlaybackQueue(controller, launcher(), backgroundScope)
        ActivitySnapshotter(controller, counted, queue, backgroundScope, INTERVAL).start()

        advanceTimeBy(INTERVAL * LOOKS_AN_HOUR + 1)

        assertEquals(1, opened)
    }

    @Test
    fun `a downloads table that fails to open is opened again, and followed`() = runTest {
        var opened = 0
        val failsOnce = object : DownloadManager by downloads {
            override fun observeDownloads() = downloads.observeDownloads().onStart {
                if (opened++ == 0) throw IOException("the disk said no")
            }
        }
        val queue = PlaybackQueue(controller, launcher(), backgroundScope)
        downloads.setDownloading(MediaItemId("ep-1"), downloadedBytes = 4_000_000, totalBytes = 10_000_000)
        ActivitySnapshotter(controller, failsOnce, queue, backgroundScope, INTERVAL).start()

        advanceTimeBy(INTERVAL * 2 + 1)

        assertEquals(1, snapshots().count { "downloading=1" in it.message })
    }

    /**
     * The point of the whole thing: a download in flight produces no transitions, so
     * without a periodic sample it is invisible for as long as it takes.
     */
    @Test
    fun `a download in flight is recorded even with nothing playing`() = runTest {
        val queue = PlaybackQueue(controller, launcher(), backgroundScope)
        downloads.setDownloading(MediaItemId("ep-1"), downloadedBytes = 4_000_000, totalBytes = 10_000_000)
        ActivitySnapshotter(controller, downloads, queue, backgroundScope, INTERVAL).start()

        advanceTimeBy(INTERVAL + 1)

        val line = snapshots().firstOrNull()?.message
        assertTrue("expected a snapshot naming the download, got: $line", line?.contains("downloading=1") == true)
        assertTrue("expected its progress, got: $line", line?.contains("40%") == true)
    }

    @Test
    fun `a download that is saved as its item plays is recorded as that`() = runTest {
        val queue = PlaybackQueue(controller, launcher(), backgroundScope)
        downloads.setDownloading(MediaItemId("ep-1"), 4_000_000, 10_000_000, DownloadPhase.BehindThePlayer)
        ActivitySnapshotter(controller, downloads, queue, backgroundScope, INTERVAL).start()

        advanceTimeBy(INTERVAL + 1)

        val line = snapshots().firstOrNull()?.message
        assertTrue("expected why it creeps, got: $line", line?.contains("40% behind-the-player") == true)
    }

    @Test
    fun `a download paused for signal is recorded as paused, with the bytes it holds`() = runTest {
        val queue = PlaybackQueue(controller, launcher(), backgroundScope)
        downloads.setDownloading(
            MediaItemId("ep-1"),
            downloadedBytes = 4_000_000,
            totalBytes = 10_000_000,
            phase = DownloadPhase.WaitingForSignal(sinceMs = 0, bytesKept = 4_000_000),
        )
        ActivitySnapshotter(controller, downloads, queue, backgroundScope, INTERVAL).start()

        advanceTimeBy(INTERVAL + 1)

        val line = snapshots().firstOrNull()?.message
        val named = line?.contains("40% waiting-for-signal(4000000B kept)") == true
        assertTrue("expected the pause named, got: $line", named)
    }

    /**
     * A paused player says the same thing every thirty seconds forever. Report 0.1.385 carried 52
     * byte-identical lines and half its four-hundred-entry buffer was heartbeats — which is how a
     * chatty log destroys the evidence it was added to provide.
     */
    @Test
    fun `an unchanged state is recorded once, not on every tick`() = runTest {
        val queue = PlaybackQueue(controller, launcher(), backgroundScope)
        downloads.setDownloading(MediaItemId("ep-1"), downloadedBytes = 4_000_000, totalBytes = 10_000_000)
        ActivitySnapshotter(controller, downloads, queue, backgroundScope, INTERVAL).start()

        advanceTimeBy(INTERVAL * 6)

        assertEquals("six identical ticks should be one line", 1, snapshots().size)
    }

    /**
     * But NOT dropped silently. A player frozen at one position for twenty minutes is a finding,
     * and it must not look like a gap in the trail — so the stretch is stated once, in seconds,
     * when something finally changes.
     */
    @Test
    fun `how long it stayed unchanged is said out loud when it changes`() = runTest {
        val queue = PlaybackQueue(controller, launcher(), backgroundScope)
        downloads.setDownloading(MediaItemId("ep-1"), downloadedBytes = 4_000_000, totalBytes = 10_000_000)
        ActivitySnapshotter(controller, downloads, queue, backgroundScope, INTERVAL).start()
        // +1 so the fourth tick has unambiguously fired; landing exactly on the boundary makes
        // the count depend on scheduler ordering rather than on the behaviour under test.
        advanceTimeBy(INTERVAL * 4 + 1)

        downloads.setDownloading(MediaItemId("ep-1"), downloadedBytes = 9_000_000, totalBytes = 10_000_000)
        advanceTimeBy(INTERVAL * 2)

        val messages = snapshots().map { it.message }
        assertTrue(
            "the unchanged stretch must be stated, got:\n${messages.joinToString("\n")}",
            messages.any { it.contains("unchanged for the next 3 snapshot(s), 3s") },
        )
        assertTrue("and the change itself recorded", messages.any { it.contains("90%") })
    }

    @Test
    fun `background requests are named in the snapshot though they are kept off the busy bar`() = runTest {
        val queue = PlaybackQueue(controller, launcher(), backgroundScope)
        downloads.setDownloading(MediaItemId("ep-1"), downloadedBytes = 1_000_000, totalBytes = 10_000_000)
        Busy.reset()
        val handle = withContext(PoliteGate.background()) { Busy.begin("www.youtube.com/feeds/videos.xml") }
        ActivitySnapshotter(controller, downloads, queue, backgroundScope, INTERVAL).start()

        advanceTimeBy(INTERVAL + 1)
        handle.close()

        val line = snapshots().single().message
        assertTrue(line, "background requests in flight (kept off the busy bar) 1" in line)
        assertTrue(line, "busy bar on" !in line)
    }

    /** A change still gets its own line immediately — collapsing must not delay real news. */
    @Test
    fun `a change is recorded on the tick it happens`() = runTest {
        val queue = PlaybackQueue(controller, launcher(), backgroundScope)
        downloads.setDownloading(MediaItemId("ep-1"), downloadedBytes = 1_000_000, totalBytes = 10_000_000)
        ActivitySnapshotter(controller, downloads, queue, backgroundScope, INTERVAL).start()
        advanceTimeBy(INTERVAL + 1)

        downloads.setDownloading(MediaItemId("ep-1"), downloadedBytes = 5_000_000, totalBytes = 10_000_000)
        advanceTimeBy(INTERVAL)

        assertEquals(2, snapshots().size)
    }

    private fun launcher() = VideoPlaybackLauncher(
        VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
        controller,
        FakeYouTubeWatchHistory(),
        InMemoryPlayHistoryStore(),
    )

    private companion object {
        const val INTERVAL = 1_000L
        const val LOOKS_AN_HOUR = 120
    }
}
