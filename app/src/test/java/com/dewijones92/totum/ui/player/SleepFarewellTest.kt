package com.dewijones92.totum.ui.player

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SleepTimer
import com.dewijones92.totum.playback.fake.FakePlaybackController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SleepFarewellTest {

    private val controller = FakePlaybackController()
    private val kidLocked = MutableStateFlow(false)
    private var foreground = true
    private var timedOutCalls = 0

    private fun playing(id: String, isPlaying: Boolean = true) = PlaybackState(
        itemId = MediaItemId(id),
        title = id,
        artist = null,
        artworkUrl = null,
        isPlaying = isPlaying,
        positionMs = 1_000,
        durationMs = 180_000,
        speed = 1f,
        wantsToPlay = isPlaying,
    )

    private fun TestScope.harness(): Pair<SleepTimer, SleepFarewell> {
        val timer = SleepTimer(controller, backgroundScope)
        val farewell = SleepFarewell(
            finished = timer.finished,
            playback = controller.state,
            kidLocked = kidLocked,
            inForeground = { foreground },
            scope = backgroundScope,
            displayFor = 4.seconds,
            onTimedOut = { timedOutCalls++ },
        )
        farewell.start()
        runCurrent()
        return timer to farewell
    }

    @Test
    fun `natural countdown finish shows farewell in foreground then auto-dismisses and notifies timeout`() = runTest {
        controller.emitState(playing("ep1"))
        val (timer, farewell) = harness()

        timer.start(2.seconds)
        advanceTimeBy(2.seconds)
        runCurrent()

        assertTrue(farewell.state.value is SleepFarewellState.Showing)
        assertEquals(0, timedOutCalls)

        advanceTimeBy(3.seconds)
        runCurrent()
        assertTrue(farewell.state.value is SleepFarewellState.Showing)

        advanceTimeBy(1.seconds)
        runCurrent()
        assertEquals(SleepFarewellState.Hidden, farewell.state.value)
        assertEquals(1, timedOutCalls)
    }

    @Test
    fun `manual cancel never triggers the farewell`() = runTest {
        controller.emitState(playing("ep1"))
        val (timer, farewell) = harness()

        timer.start(5.seconds)
        runCurrent()
        timer.cancel()
        advanceTimeBy(10.seconds)
        runCurrent()

        assertEquals(SleepFarewellState.Hidden, farewell.state.value)
        assertEquals(0, timedOutCalls)
    }

    @Test
    fun `tapping dismisses immediately without calling onTimedOut`() = runTest {
        controller.emitState(playing("ep1"))
        val (timer, farewell) = harness()

        timer.stopAfterCurrentItem()
        runCurrent()
        assertTrue(timer.firesAfter(MediaItemId("ep1")))
        runCurrent()
        assertTrue(farewell.state.value is SleepFarewellState.Showing)

        farewell.dismiss("tapped")
        assertEquals(SleepFarewellState.Hidden, farewell.state.value)

        advanceTimeBy(10.seconds)
        runCurrent()
        assertEquals(0, timedOutCalls)
    }

    @Test
    fun `starting playback dismisses the farewell immediately`() = runTest {
        controller.emitState(playing("ep1", isPlaying = false))
        val (timer, farewell) = harness()

        timer.stopAfterCurrentItem()
        runCurrent()
        assertTrue(timer.firesAfter(MediaItemId("ep1")))
        runCurrent()
        assertTrue(farewell.state.value is SleepFarewellState.Showing)

        controller.emitState(playing("ep1", isPlaying = true))
        runCurrent()
        assertEquals(SleepFarewellState.Hidden, farewell.state.value)
        assertEquals(0, timedOutCalls)
    }

    @Test
    fun `delayed pause right after finish does not falsely dismiss before a fresh play`() = runTest {
        controller.emitState(playing("ep1", isPlaying = true))
        val (timer, farewell) = harness()

        timer.stopAfterCurrentItem()
        runCurrent()
        assertTrue(timer.firesAfter(MediaItemId("ep1")))
        runCurrent()
        assertTrue(farewell.state.value is SleepFarewellState.Showing)

        controller.emitState(playing("ep1", isPlaying = false))
        runCurrent()
        assertTrue(farewell.state.value is SleepFarewellState.Showing)

        controller.emitState(playing("ep1", isPlaying = true))
        runCurrent()
        assertEquals(SleepFarewellState.Hidden, farewell.state.value)
    }

    @Test
    fun `backgrounded app skips the farewell`() = runTest {
        foreground = false
        controller.emitState(playing("ep1"))
        val (timer, farewell) = harness()

        timer.start(2.seconds)
        advanceTimeBy(2.seconds)
        runCurrent()

        assertEquals(SleepFarewellState.Hidden, farewell.state.value)
        assertEquals(0, timedOutCalls)
    }

    @Test
    fun `kid lock suppresses and dismisses the farewell`() = runTest {
        kidLocked.value = true
        controller.emitState(playing("ep1"))
        val (timer, farewell) = harness()

        timer.start(2.seconds)
        advanceTimeBy(2.seconds)
        runCurrent()
        assertEquals(SleepFarewellState.Hidden, farewell.state.value)

        kidLocked.value = false
        controller.emitState(playing("ep2"))
        timer.stopAfterCurrentItem()
        runCurrent()
        assertTrue(timer.firesAfter(MediaItemId("ep2")))
        runCurrent()
        assertTrue(farewell.state.value is SleepFarewellState.Showing)

        kidLocked.value = true
        runCurrent()
        assertEquals(SleepFarewellState.Hidden, farewell.state.value)
    }
}
