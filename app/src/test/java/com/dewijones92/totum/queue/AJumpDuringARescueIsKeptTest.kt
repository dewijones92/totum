package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.SeekSteps
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A rescue takes the place first and starts seconds later. What a person jumps to in between is where it starts. */
@OptIn(ExperimentalCoroutinesApi::class)
class AJumpDuringARescueIsKeptTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()

    private fun queue() = PlaybackQueue(
        controller = controller,
        launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        scope = CoroutineScope(dispatcher),
        refresh = { delay(RESCUE_MS) },
        playsTheOtherFile = { true },
    )

    private fun episode(id: String = "ep:1", file: String = "https://feed.test/ep.mp3") = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = "An episode",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of(file),
        ),
        handle = PlayHandle.Podcast(audioUrl = HttpUrl.of("https://feed.test/ep.mp3")),
    )

    /** One rescue from [PLACE] with [meanwhile] in the middle of it. */
    private fun TestScope.rescued(queue: PlaybackQueue, meanwhile: suspend () -> Unit) {
        launch { queue.replayCurrent(positionMs = PLACE) }
        advanceTimeBy(RESCUE_MS / 2)
        launch { meanwhile() }
        advanceUntilIdle()
    }

    private fun TestScope.playing(item: PlayableItem = episode()): PlaybackQueue = queue().also {
        launch { it.playAll(listOf(item)) }
        advanceUntilIdle()
    }

    private fun assertStartedAt(positionMs: Long, jumpedDuring: String?) {
        assertEquals("the place it started at", positionMs, controller.lastStartPositionMs)
        assertEquals("whether that was a jump", jumpedDuring, controller.lastJump?.during)
    }

    @Test
    fun `the rescue starts where the person jumped to`() = runTest(dispatcher) {
        rescued(playing()) { controller.seekTo(JUMP) }

        assertStartedAt(JUMP, jumpedDuring = "replay")
    }

    @Test
    fun `the last of two jumps wins`() = runTest(dispatcher) {
        rescued(playing()) {
            controller.seekTo(JUMP)
            controller.seekTo(JUMP / 2)
            controller.seekForward()
        }

        assertStartedAt(JUMP / 2 + SeekSteps.FORWARD_MS, jumpedDuring = "replay")
    }

    @Test
    fun `a jump to the very start is a jump, and not a look at the saved place`() = runTest(dispatcher) {
        rescued(playing()) { controller.seekTo(0) }

        assertStartedAt(0, jumpedDuring = "replay")
    }

    @Test
    fun `an item marked unplayed meanwhile starts at its beginning`() = runTest(dispatcher) {
        rescued(playing()) { controller.resetToStart(MediaItemId("ep:1")) }

        assertStartedAt(0, jumpedDuring = "replay")
    }

    @Test
    fun `a place that only moved on is no jump`() = runTest(dispatcher) {
        rescued(playing()) { controller.emitState(controller.state.value!!.copy(positionMs = PLACE + 5_000)) }

        assertStartedAt(PLACE, jumpedDuring = null)
    }

    @Test
    fun `a jump from before the rescue is in its place already`() = runTest(dispatcher) {
        val queue = playing()
        controller.seekTo(JUMP)

        rescued(queue) {}

        assertStartedAt(PLACE, jumpedDuring = null)
    }

    @Test
    fun `it is kept on a TV too`() = runTest(dispatcher) {
        val queue = playing()
        controller.emitState(controller.state.value!!.copy(onCastDevice = true))

        rescued(queue) { controller.seekTo(JUMP) }

        assertStartedAt(JUMP, jumpedDuring = "replay")
    }

    @Test
    fun `an item played instead does not start at a jump on the one before it`() = runTest(dispatcher) {
        val queue = playing()
        rescued(queue) {
            controller.seekTo(JUMP)
            queue.playAll(listOf(episode("ep:2")))
        }
        assertEquals("ep:2", controller.lastItem?.id?.value)
        assertStartedAt(0, jumpedDuring = null)

        queue.playAll(listOf(episode()))
        advanceUntilIdle()

        assertStartedAt(0, jumpedDuring = null)
    }

    @Test
    fun `tapping the item again lets go of the jump`() = runTest(dispatcher) {
        val queue = playing()
        rescued(queue) {
            controller.seekTo(JUMP)
            queue.playAll(listOf(episode()))
            delay(1)
            assertNull("the tap starts where any tap does", controller.lastJump)
        }

        assertStartedAt(PLACE, jumpedDuring = null)
    }

    @Test
    fun `the next rescue takes its own place`() = runTest(dispatcher) {
        val queue = playing()
        rescued(queue) { controller.seekTo(JUMP) }

        rescued(queue) {}

        assertStartedAt(PLACE, jumpedDuring = null)
    }

    @Test
    fun `an item that is repeated starts at its beginning, whatever was jumped to before`() = runTest(dispatcher) {
        val queue = playing()
        rescued(queue) {
            controller.seekTo(JUMP)
            queue.replayCurrent(positionMs = 0, reason = PlayReason.RepeatOne)
        }

        assertStartedAt(0, jumpedDuring = null)
    }

    @Test
    fun `a jump during the first of two rescues at once is kept by both`() = runTest(dispatcher) {
        val queue = playing()
        rescued(queue) {
            controller.seekTo(JUMP)
            assertTrue("the quicker one did not play", queue.playCurrentWithoutThePicture(PLACE))
            assertStartedAt(JUMP, jumpedDuring = "sound-only rescue")
        }

        assertEquals("the slower one undid it", JUMP, controller.lastStartPositionMs)
    }

    /** The launcher starts some rescues by itself: another picture, SABR, one height lower. They end here too. */
    @Test
    fun `a start that does not go through the queue goes to the jump`() = runTest(dispatcher) {
        val rescues = RescueIntent(controller) { 0L }
        val item = episode().item
        controller.play(item, MediaKind.VIDEO, skipSegments = emptyList(), subtitles = emptyList())

        launch {
            rescues.keeping(item.id, "SABR rescue", askedBy = "stall") {
                delay(RESCUE_MS)
                controller.play(
                    item,
                    MediaKind.VIDEO,
                    startPositionMs = PLACE,
                    skipSegments = emptyList(),
                    subtitles = emptyList(),
                )
                true
            }
        }
        advanceTimeBy(RESCUE_MS / 2)
        controller.seekTo(JUMP)
        advanceUntilIdle()

        assertStartedAt(JUMP, jumpedDuring = "SABR rescue (stall)")
    }

    @Test
    fun `a rescue that fails leaves no jump behind`() = runTest(dispatcher) {
        val rescues = RescueIntent(controller) { 0L }
        val item = episode().item
        controller.play(item, MediaKind.VIDEO, skipSegments = emptyList(), subtitles = emptyList())

        rescues.keeping(item.id, "SABR rescue") {
            controller.seekTo(JUMP)
            false
        }
        controller.play(
            item,
            MediaKind.VIDEO,
            startPositionMs = PLACE,
            skipSegments = emptyList(),
            subtitles = emptyList(),
        )

        assertStartedAt(PLACE, jumpedDuring = null)
    }

    @Test
    fun `a jump while it changes between sound and picture is kept`() = runTest(dispatcher) {
        val playable = episode()
        controller.play(playable.item, MediaKind.VIDEO, skipSegments = emptyList(), subtitles = emptyList())
        val switch = QueueModeSwitch(controller, playing = { playable }, playNow = { false }) { item, at, _ ->
            delay(RESCUE_MS)
            controller.play(
                item.item,
                MediaKind.VIDEO,
                startPositionMs = at,
                skipSegments = emptyList(),
                subtitles = emptyList(),
            )
            true
        }

        launch { switch.current(playable.item.id) }
        advanceTimeBy(RESCUE_MS / 2)
        controller.seekTo(JUMP)
        advanceUntilIdle()

        assertStartedAt(JUMP, jumpedDuring = "switch between sound and picture")
    }

    @Test
    fun `a switch between Listen and Watch during the rescue does not lose the jump`() = runTest(dispatcher) {
        switchedDuringARescue { controller.seekTo(JUMP) }

        assertStartedAt(JUMP, jumpedDuring = SWITCH)
    }

    @Test
    fun `nor a jump to the very start`() = runTest(dispatcher) {
        switchedDuringARescue { controller.seekTo(0) }

        assertStartedAt(0, jumpedDuring = SWITCH)
    }

    @Test
    fun `without a jump the rescue goes on where the switch did, and not back to its own older place`() =
        runTest(dispatcher) {
            switchedDuringARescue {
                controller.emitState(controller.state.value!!.copy(positionMs = PLACE + 15_000))
            }

            assertStartedAt(PLACE + 15_000, jumpedDuring = SWITCH)
        }

    @Test
    fun `an item that had ended when it was switched starts at its beginning, whatever was jumped to before`() =
        runTest(dispatcher) {
            val queue = playing()
            rescued(queue) {
                controller.seekTo(JUMP)
                controller.emitState(controller.state.value!!.copy(hasEnded = true))
                assertTrue("the switch did not play", queue.switchCurrentMode(MediaItemId("ep:1")))
                assertStartedAt(0, jumpedDuring = null)
            }
        }

    @Test
    fun `a rescue goes on where the item moved to another device, and not back to its own older place`() =
        runTest(dispatcher) {
            val queue = playing(episode(file = "https://feed.test/film.mp4"))
            rescued(queue) {
                controller.emitState(controller.state.value!!.copy(positionMs = PLACE + 15_000))
                assertTrue("it was not started for the device", queue.followTheDevice("a TV"))
                assertEquals("the item and the device", 2, controller.played.size)
            }

            assertEquals("and then the rescue", 3, controller.played.size)
            assertStartedAt(PLACE + 15_000, jumpedDuring = "switch (the device changed)")
        }

    /** The switch starts the item at once, and the rescue starts it again when it is ready. */
    private fun TestScope.switchedDuringARescue(before: () -> Unit) {
        val queue = playing()
        rescued(queue) {
            before()
            assertTrue("the switch did not play", queue.switchCurrentMode(MediaItemId("ep:1")))
            assertEquals("the item and the switch", 2, controller.played.size)
        }
        assertEquals("and then the rescue", 3, controller.played.size)
    }

    private companion object {
        const val SWITCH = "switch between sound and picture"
        const val RESCUE_MS = 26_000L
        const val PLACE = 60_000L
        const val JUMP = 900_000L
    }
}
