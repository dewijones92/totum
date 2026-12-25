package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.music.RADIO_GROUP_PREFIX
import com.dewijones92.totum.playback.AutoAdvancer
import com.dewijones92.totum.playback.SleepTimer
import com.dewijones92.totum.playback.SleepTimerState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.playback.followsByItself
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

    private inner class Playing(
        scope: TestScope,
        items: List<String> = listOf("one", "two", "three"),
        repeat: RepeatMode = RepeatMode.OFF,
        autoPlay: Boolean = true,
        group: QueueGroup = QueueGroup("group", "A group"),
    ) {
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
        val timer = SleepTimer(
            controller,
            scope.backgroundScope,
            movesOnByItself = { followsByItself(autoPlay, repeat) },
        )

        init {
            AutoAdvancer(
                events = controller.events,
                advance = {
                    delay(LOOK_UP_MS)
                    queue.continueInKind()
                },
                whenQueueEmpty = {},
                isEnabled = { autoPlay },
                scope = scope.backgroundScope,
                repeat = { repeat },
                replay = {
                    delay(LOOK_UP_MS)
                    queue.replayCurrent(positionMs = 0, reason = PlayReason.RepeatOne)
                },
                fromTheTop = { queue.playFromTheTop() },
                restartGroup = {
                    delay(LOOK_UP_MS)
                    queue.repeatGroupAfter(it)
                },
                sleepsAfter = timer::firesAfter,
            ).start()
            queue.playAll(items.map(::episode), group)
        }
    }

    private fun current() = controller.state.value!!.itemId.value

    private fun TestScope.countdownEndsWhileTheNextIsLookedUp(playing: Playing = Playing(this)): Playing {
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
    fun `a radio is stopped as its next song starts, after a song the person tapped`() = runTest(dispatcher) {
        val radio = QueueGroup("${RADIO_GROUP_PREFIX}RDabc", "Radio · Jazz")
        countdownEndsWhileTheNextIsLookedUp(Playing(this, group = radio))

        advanceTimeBy(LOOK_UP_MS)
        runCurrent()

        assertEquals("two", current())
        assertEquals(PlayReason.Radio("Radio · Jazz", carriedOn = true), controller.state.value!!.playReason)
        assertFalse("the radio went on playing with no timer", controller.state.value!!.wantsToPlay)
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

    private fun TestScope.theOnlyItemRepeats(repeat: RepeatMode, why: PlayReason, autoPlay: Boolean = true) {
        val playing = Playing(this, items = listOf("one"), repeat = repeat, autoPlay = autoPlay)
        runCurrent()
        controller.endCurrent()
        advanceTimeBy(LOOK_UP_MS)
        runCurrent()
        assertEquals("the first round did not start by itself", listOf("one", "one"), controller.played)
        assertEquals(why, controller.state.value!!.playReason)
        assertTrue(controller.state.value!!.wantsToPlay)

        playing.timer.start(10.seconds)
        advanceTimeBy(8.seconds)
        controller.endCurrent()
        advanceTimeBy(LOOK_UP_MS)
        runCurrent()

        assertEquals("the second round never started", 3, controller.played.size)
        assertFalse("the only item went on playing with no timer", controller.state.value!!.wantsToPlay)
        assertEquals(SleepTimerState.Off, playing.timer.state.value)
    }

    @Test
    fun `the only item of a repeated queue is stopped as it starts again`() = runTest(dispatcher) {
        theOnlyItemRepeats(RepeatMode.QUEUE, PlayReason.RepeatQueue)
    }

    @Test
    fun `the only item of a repeated group is stopped as it starts again`() = runTest(dispatcher) {
        theOnlyItemRepeats(RepeatMode.GROUP, PlayReason.RepeatGroup("A group"))
    }

    @Test
    fun `an item on repeat one is stopped as it starts again`() = runTest(dispatcher) {
        theOnlyItemRepeats(RepeatMode.ONE, PlayReason.RepeatOne)
    }

    @Test
    fun `an item on repeat one is stopped as it starts again with auto-play off too`() = runTest(dispatcher) {
        theOnlyItemRepeats(RepeatMode.ONE, PlayReason.RepeatOne, autoPlay = false)
    }

    @Test
    fun `with auto-play off only repeat one brings something by itself`() {
        assertEquals(listOf(RepeatMode.ONE), RepeatMode.entries.filter { followsByItself(autoPlay = false, it) })
        assertEquals(RepeatMode.entries, RepeatMode.entries.filter { followsByItself(autoPlay = true, it) })
    }

    private companion object {
        const val LOOK_UP_MS = 20_000L
    }
}
