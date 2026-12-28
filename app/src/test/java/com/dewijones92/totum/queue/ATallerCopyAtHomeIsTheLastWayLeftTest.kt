package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlayedFrom
import com.dewijones92.totum.domain.Refusal
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.StreamFailure
import com.dewijones92.totum.playback.StreamFailure.Reason
import com.dewijones92.totum.playback.StreamRecovery
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The real queue and the real recovery together, for a video whose copy at home is taller than this device decodes. */
@OptIn(ExperimentalCoroutinesApi::class)
class ATallerCopyAtHomeIsTheLastWayLeftTest {

    private val controller = FakePlaybackController()
    private val engine = FakeYtDlpEngine()
    private val refused = mutableListOf<RefusedTap>()
    private var offline = false
    private var movedOn = 0

    private fun TestScope.queue(homeHeight: Int = 2160): PlaybackQueue {
        val queue = PlaybackQueue(
            controller = controller,
            launcher = VideoPlaybackLauncher(
                VideoResolver(engine, SkipSegmentSource { emptyList() }),
                controller,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope = backgroundScope,
            atHome = { HomeCopy(HttpUrl.of(HOME), audioOnly = false, height = homeHeight) },
            tallestHere = { 1080 },
            offline = { offline },
        )
        StreamRecovery(
            failures = controller.streamFailures,
            replay = { queue.replayCurrent(it) },
            moveOn = {
                movedOn++
                true
            },
            playWithoutTheStream = queue::playCurrentWithoutItsStream,
            freshStarts = queue.freshStarts,
            forgetResolved = queue::forgetResolved,
            onSabrStalled = {},
            awaitNetwork = {},
            scope = backgroundScope,
            backoffMs = 0,
        ).start()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { queue.refusedTaps.collect { refused += it } }
        runCurrent()
        return queue
    }

    private fun onItsSite() = engine.registerMedia(WATCH, FakeYtDlpEngine.sampleMetadata(ID))

    /** Where the last play came from, and how many there have been. */
    private fun TestScope.settled(): Pair<String?, Int> {
        advanceUntilIdle()
        runCurrent()
        return controller.lastItem?.mediaUrl?.value to controller.played.size
    }

    private suspend fun TestScope.fails(): Pair<String?, Int> {
        controller.failStream(StreamFailure(MediaItemId(ID), PLACE, Reason.Rejected))
        return settled()
    }

    @Test
    fun `a video that is gone from its site plays from home, and nobody is told that it would not`() = runTest {
        val queue = queue()

        assertTrue(queue.playNow(video()))

        assertEquals(HOME to 1, settled())
        assertEquals(MediaItemId(ID) to PlayedFrom.PI, queue.playedFrom.value)
        assertEquals(emptyList<RefusedTap>(), refused)
    }

    @Test
    fun `a refused stream gives way to it at the same place, and it is given up on if it fails too`() = runTest {
        onItsSite()
        queue().playNow(video())
        assertEquals(STREAM to 1, settled())

        assertEquals("the stream gets its second chance", STREAM to 2, fails())
        assertEquals(HOME to 3, fails())
        assertEquals(PLACE, controller.lastStartPositionMs)

        assertEquals("one fault does not end it", HOME to 4, fails())
        assertEquals("it was tried, so it does not come back", HOME to 4, fails())
        assertEquals(1, movedOn)
    }

    @Test
    fun `one that fits this device was the first choice, so it does not come back`() = runTest {
        queue(homeHeight = 1080).playNow(video())
        assertEquals(HOME to 1, settled())

        assertEquals(HOME to 2, fails())
        assertEquals(HOME to 2, fails())
        assertEquals(1, movedOn)
    }

    @Test
    fun `playing it again asks for the stream first`() = runTest {
        val queue = queue()
        queue.playNow(video())
        assertEquals(HOME to 1, settled())
        onItsSite()

        queue.playAt(0, reason = null)

        assertEquals(STREAM to 2, settled())
    }

    @Test
    fun `with no network it is refused for that reason`() = runTest {
        offline = true

        queue().playNow(video())

        assertEquals(null to 0, settled())
        assertEquals(listOf<Refusal?>(Refusal.NotOnThisDevice), refused.map { it.reason })
    }

    private fun video() = PlayableItem(
        item = MediaItem(
            id = MediaItemId(ID),
            sourceId = SourceId("youtube"),
            title = "a video",
            publishedAt = null,
            duration = null,
            mediaUrl = WATCH,
        ),
        handle = PlayHandle.Video(WATCH),
    )

    private companion object {
        const val ID = "aaaaaaaaaaa"
        const val HOME = "https://home.test/fetch/files/aaaaaaaaaaa"
        const val STREAM = "https://cdn.example.com/aaaaaaaaaaa.mp4"
        const val PLACE = 600_000L
        val WATCH = HttpUrl.of("https://www.youtube.com/watch?v=aaaaaaaaaaa")
    }
}
