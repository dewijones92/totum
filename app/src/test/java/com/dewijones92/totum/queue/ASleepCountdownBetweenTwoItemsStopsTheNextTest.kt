package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.AutoAdvancer
import com.dewijones92.totum.playback.SleepTimer
import com.dewijones92.totum.playback.SleepTimerState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ASleepCountdownBetweenTwoItemsStopsTheNextTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()

    private fun episode(id: String) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        handle = PlayHandle.Podcast(audioUrl = HttpUrl.of("https://feed.test/$id.mp3")),
    )

    private inner class Playing(scope: TestScope) {
        val queue = PlaybackQueue(
            controller = controller,
            launcher = VideoPlaybackLauncher(
                VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                controller,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope = CoroutineScope(dispatcher),
        )
        val timer = SleepTimer(controller, scope.backgroundScope, movesOnByItself = { true })

        init {
            AutoAdvancer(
                events = controller.events,
                advance = {
                    delay(LOOK_UP_MS)
                    queue.continueInKind()
                },
                whenQueueEmpty = {},
                isEnabled = { true },
                scope = scope.backgroundScope,
                sleepsAfter = timer::firesAfter,
            ).start()
            queue.playAll(listOf(episode("one"), episode("two"), episode("three")))
        }
    }

    private fun current() = controller.state.value!!.itemId.value

    private fun TestScope.countdownEndsWhileTheNextIsLookedUp(): Playing {
        val playing = Playing(this)
        runCurrent()
        assertEquals("one", current())
        playing.timer.start(10.seconds)
        advanceTimeBy(8.seconds)
        controller.endCurrent()
        advanceTimeBy(5.seconds)
        assertEquals("the gap is over too soon to prove anything", "one", current())
        return playing
    }

    @Test
    fun `the item the queue moves on to is stopped as it starts`() = runTest(dispatcher) {
        val playing = countdownEndsWhileTheNextIsLookedUp()

        advanceTimeBy(LOOK_UP_MS)
        runCurrent()

        assertEquals("two", current())
        assertFalse("the next item went on playing with no timer", controller.state.value!!.wantsToPlay)
        assertEquals(SleepTimerState.Off, playing.timer.state.value)
    }

    @Test
    fun `an item tapped in the queue during the gap plays on`() = runTest(dispatcher) {
        val playing = countdownEndsWhileTheNextIsLookedUp()

        playing.queue.jumpTo(2)
        advanceTimeBy(1.seconds)

        assertEquals("three", current())
        assertTrue("a tapped item was stopped", controller.state.value!!.wantsToPlay)
        assertEquals(SleepTimerState.Off, playing.timer.state.value)
    }

    private companion object {
        const val LOOK_UP_MS = 20_000L
    }
}
