package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.AutoAdvancer
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class APeekResumesTheInterruptedItemTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()

    private fun episode(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = "Episode $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun TestScope.rig(): Pair<PlaybackQueue, CoroutineScope> {
        val work = CoroutineScope(coroutineContext + SupervisorJob())
        val queue = PlaybackQueue(
            controller = controller,
            launcher = VideoPlaybackLauncher(
                VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                controller,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope = work,
        )
        AutoAdvancer(
            events = controller.events,
            advance = { queue.continueInKind() },
            whenQueueEmpty = {},
            isEnabled = { true },
            scope = work,
            isStillPlaying = { id -> queue.nowPlaying.value?.item?.id == id },
        ).start()
        return queue to work
    }

    @Test
    fun `finishing a peeked item resumes the interrupted current queue item at its saved position`() =
        runTest(dispatcher) {
            val (queue, work) = rig()
            queue.playAll(listOf(episode("a"), episode("b"), episode("c")))
            advanceUntilIdle()
            controller.seekTo(42_000L)

            assertTrue(queue.peek(episode("peeked")))
            advanceUntilIdle()
            assertTrue(queue.hasInterruptedPeek)
            assertEquals("peeked", controller.state.value?.itemId?.value)

            controller.endCurrent()
            advanceUntilIdle()

            assertFalse(queue.hasInterruptedPeek)
            assertEquals(0, queue.state.value.currentIndex)
            assertEquals("a", queue.nowPlaying.value?.item?.id?.value)
            assertEquals(42_000L, controller.state.value?.positionMs)
            work.cancel()
        }

    @Test
    fun `peeking another item already in the queue still resumes the interrupted item when finished`() =
        runTest(dispatcher) {
            val (queue, work) = rig()
            queue.playAll(listOf(episode("a"), episode("b"), episode("c")))
            advanceUntilIdle()
            controller.seekTo(18_500L)

            assertTrue(queue.peek(episode("c")))
            advanceUntilIdle()
            assertEquals("c", controller.state.value?.itemId?.value)

            controller.endCurrent()
            advanceUntilIdle()

            assertEquals(0, queue.state.value.currentIndex)
            assertEquals("a", queue.nowPlaying.value?.item?.id?.value)
            assertEquals(18_500L, controller.state.value?.positionMs)
            work.cancel()
        }

    @Test
    fun `a second peek while peeking still returns to the original interrupted item`() = runTest(dispatcher) {
        val (queue, work) = rig()
        queue.playAll(listOf(episode("a"), episode("b")))
        advanceUntilIdle()
        controller.seekTo(33_000L)

        assertTrue(queue.peek(episode("peek-1")))
        advanceUntilIdle()
        assertTrue(queue.peek(episode("peek-2")))
        advanceUntilIdle()

        controller.endCurrent()
        advanceUntilIdle()

        assertEquals(0, queue.state.value.currentIndex)
        assertEquals("a", queue.nowPlaying.value?.item?.id?.value)
        assertEquals(33_000L, controller.state.value?.positionMs)
        work.cancel()
    }

    @Test
    fun `an Explore peek still advances to the next queue item when finished`() = runTest(dispatcher) {
        val (queue, work) = rig()
        queue.playAll(listOf(episode("a"), episode("b")))
        advanceUntilIdle()

        assertTrue(queue.peek(episode("related"), reason = PlayReason.Explore("Episode a")))
        advanceUntilIdle()
        assertFalse(queue.hasInterruptedPeek)

        controller.endCurrent()
        advanceUntilIdle()

        assertEquals(1, queue.state.value.currentIndex)
        assertEquals("b", queue.nowPlaying.value?.item?.id?.value)
        work.cancel()
    }

    @Test
    fun `if the interrupted item was removed during peek, finishing advances to the next item`() =
        runTest(dispatcher) {
            val (queue, work) = rig()
            queue.playAll(listOf(episode("a"), episode("b")))
            advanceUntilIdle()
            controller.seekTo(15_000L)

            assertTrue(queue.peek(episode("peeked")))
            advanceUntilIdle()
            queue.removeAt(0)
            advanceUntilIdle()

            controller.endCurrent()
            advanceUntilIdle()

            assertEquals(0, queue.state.value.currentIndex)
            assertEquals("b", queue.nowPlaying.value?.item?.id?.value)
            work.cancel()
        }
}
