package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.playback.fake.FakePlaybackController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerBetweenItemsTest {

    private val controller = FakePlaybackController()
    private var autoPlay = true

    private fun playing(id: String, why: PlayReason?) = PlaybackState(
        itemId = MediaItemId(id),
        title = id,
        artist = null,
        artworkUrl = null,
        isPlaying = true,
        positionMs = 0,
        durationMs = 180_000,
        speed = 1f,
        wantsToPlay = true,
        playReason = why,
    )

    private fun TestScope.endedAsTheCountdownRanOut(
        fade: Duration = Duration.ZERO,
        first: PlayReason = PlayReason.Chosen(ChosenWay.TAP),
    ): SleepTimer {
        controller.emitState(playing("one", first))
        val timer = SleepTimer(controller, backgroundScope, { fade }, movesOnByItself = { autoPlay })
        timer.start(10.seconds)
        advanceTimeBy(9.seconds)
        controller.endCurrent()
        advanceTimeBy(2.seconds)
        return timer
    }

    private fun plays() = controller.state.value!!.wantsToPlay

    @Test
    fun `every kind of item that follows by itself is paused`() {
        val byItself = listOf(
            PlayReason.Next("A series"),
            PlayReason.RepeatGroup("A series"),
            PlayReason.RepeatQueue,
            PlayReason.Explore("one"),
            PlayReason.RelatedAfterQueue("one"),
            PlayReason.NewUpload,
        )
        byItself.forEach { why ->
            runTest {
                val timer = endedAsTheCountdownRanOut()
                assertEquals(why.diagName, SleepTimerState.Running(Duration.ZERO), timer.state.value)

                controller.emitState(playing("two", why))
                runCurrent()

                assertFalse("${why.diagName} went on playing with no timer", plays())
                assertEquals(SleepTimerState.Off, timer.state.value)
            }
        }
    }

    @Test
    fun `an item the person started in the gap is never paused`() {
        val byThePerson = ChosenWay.entries.map { PlayReason.Chosen(it) } +
            listOf(PlayReason.Previous(null), PlayReason.Radio("Another station"), null)
        byThePerson.forEach { why ->
            runTest {
                val timer = endedAsTheCountdownRanOut()

                controller.emitState(playing("two", why))
                runCurrent()
                advanceTimeBy(120.seconds)

                assertTrue("$why was paused, though a person started it", plays())
                assertEquals(SleepTimerState.Off, timer.state.value)
            }
        }
    }

    @Test
    fun `the next song of the same radio station is paused`() = runTest {
        endedAsTheCountdownRanOut(first = PlayReason.Radio("Piano"))

        controller.emitState(playing("two", PlayReason.Radio("Piano")))
        runCurrent()

        assertFalse(plays())
    }

    @Test
    fun `playing the ended item again is the person's act`() = runTest {
        endedAsTheCountdownRanOut()

        controller.emitState(playing("one", PlayReason.Chosen(ChosenWay.TAP)))
        runCurrent()
        advanceTimeBy(120.seconds)

        assertTrue(plays())
    }

    @Test
    fun `with auto-play off the timer ends at once`() = runTest {
        autoPlay = false

        val timer = endedAsTheCountdownRanOut()

        assertEquals(SleepTimerState.Off, timer.state.value)
    }

    @Test
    fun `when nothing follows the timer ends within a minute`() = runTest {
        val timer = endedAsTheCountdownRanOut()
        advanceTimeBy(55.seconds)
        assertEquals(SleepTimerState.Running(Duration.ZERO), timer.state.value)

        advanceTimeBy(5.seconds)
        assertEquals(SleepTimerState.Off, timer.state.value)

        controller.emitState(playing("two", PlayReason.Next(null)))
        runCurrent()
        assertTrue("a timer that has ended paused something", plays())
    }

    @Test
    fun `an item that ended long before zero is not waited on`() = runTest {
        controller.emitState(playing("one", null))
        val timer = SleepTimer(controller, backgroundScope, movesOnByItself = { true })
        timer.start(120.seconds)
        advanceTimeBy(10.seconds)
        controller.endCurrent()
        advanceTimeBy(111.seconds)

        assertEquals(SleepTimerState.Off, timer.state.value)
    }

    @Test
    fun `cancelling in the gap lets the next item play`() = runTest {
        val timer = endedAsTheCountdownRanOut()

        timer.cancel()
        controller.emitState(playing("two", PlayReason.Next(null)))
        runCurrent()

        assertTrue(plays())
    }

    @Test
    fun `the sound stays down until it is settled and is full again after`() = runTest {
        endedAsTheCountdownRanOut(fade = 5.seconds)
        assertTrue("the gap undid the fade: ${controller.fadeLevels}", controller.fadeLevels.last() < 1f)

        controller.emitState(playing("two", PlayReason.Next(null)))
        runCurrent()

        assertFalse(plays())
        assertEquals(1f, controller.fadeLevels.last(), 0f)
    }

    @Test
    fun `an item the person started is heard at full volume`() = runTest {
        endedAsTheCountdownRanOut(fade = 5.seconds)

        controller.emitState(playing("two", PlayReason.Chosen(ChosenWay.TAP)))
        runCurrent()

        assertTrue(plays())
        assertEquals(1f, controller.fadeLevels.last(), 0f)
    }
}
