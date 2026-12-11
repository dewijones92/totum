package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.Chapter
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.fake.FakePlaybackController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerChapterTest {

    private val controller = FakePlaybackController()

    private val chapters = listOf(
        Chapter(0.minutes, "Intro"),
        Chapter(10.minutes, "The long middle"),
        Chapter(40.minutes, "Questions"),
    )

    private fun playing(
        id: String = "ep",
        positionMs: Long,
        chapters: List<Chapter> = this.chapters,
        speed: Float = 1f,
    ) = PlaybackState(
        itemId = MediaItemId(id),
        title = id,
        artist = null,
        artworkUrl = null,
        isPlaying = true,
        positionMs = positionMs,
        durationMs = 60 * 60_000L,
        speed = speed,
        wantsToPlay = true,
        chapters = chapters,
    )

    private fun TestScope.timer() = SleepTimer(controller, backgroundScope) { 20.seconds }

    @Test
    fun `it arms for the chapter playing and names it`() = runTest {
        controller.emitState(playing(positionMs = 12 * 60_000L))
        val timer = timer()

        assertTrue("offered when the item has chapters", timer.stopAtEndOfChapter())
        runCurrent()

        assertEquals(SleepTimerState.AtEndOfChapter("The long middle"), timer.state.value)
        assertTrue("still playing until the boundary", controller.state.value!!.isPlaying)
    }

    @Test
    fun `an item without chapters is refused and nothing is armed`() = runTest {
        controller.emitState(playing(positionMs = 12 * 60_000L, chapters = emptyList()))
        val timer = timer()

        assertFalse(timer.stopAtEndOfChapter())

        assertEquals(SleepTimerState.Off, timer.state.value)
    }

    @Test
    fun `reaching the next chapter pauses and ends the timer`() = runTest {
        controller.emitState(playing(positionMs = 12 * 60_000L))
        val timer = timer()
        timer.stopAtEndOfChapter()
        runCurrent()

        controller.emitState(playing(positionMs = 39 * 60_000L + 59_500))
        runCurrent()
        assertTrue("half a second early: still playing", controller.state.value!!.isPlaying)

        controller.emitState(playing(positionMs = 40 * 60_000L + 300))
        runCurrent()

        assertFalse("paused at the boundary", controller.state.value!!.isPlaying)
        assertEquals(SleepTimerState.Off, timer.state.value)
    }

    @Test
    fun `seeking into a later chapter moves the stop to that chapter's end and does not fire`() = runTest {
        controller.emitState(playing(positionMs = 12 * 60_000L))
        val timer = timer()
        timer.stopAtEndOfChapter()
        runCurrent()

        controller.emitState(playing(positionMs = 2 * 60_000L))
        runCurrent()

        assertTrue(controller.state.value!!.isPlaying)
        assertEquals(SleepTimerState.AtEndOfChapter("Intro"), timer.state.value)
    }

    @Test
    fun `the last chapter stops with the item, through the queue's own question`() = runTest {
        controller.emitState(playing(positionMs = 50 * 60_000L))
        val timer = timer()

        assertTrue(timer.stopAtEndOfChapter())
        runCurrent()

        assertEquals(SleepTimerState.AtEndOfChapter("Questions"), timer.state.value)
        assertTrue("the queue asks as the item ends", timer.firesAfter(MediaItemId("ep")))
        assertEquals(SleepTimerState.Off, timer.state.value)
    }

    @Test
    fun `moving to another item pauses and ends the timer`() = runTest {
        controller.emitState(playing(positionMs = 12 * 60_000L))
        val timer = timer()
        timer.stopAtEndOfChapter()
        runCurrent()

        controller.emitState(playing(id = "elsewhere", positionMs = 0))
        runCurrent()

        assertFalse(controller.state.value!!.isPlaying)
        assertEquals(SleepTimerState.Off, timer.state.value)
    }

    @Test
    fun `cancelling leaves playback alone`() = runTest {
        controller.emitState(playing(positionMs = 12 * 60_000L))
        val timer = timer()
        timer.stopAtEndOfChapter()
        runCurrent()

        timer.cancel()
        controller.emitState(playing(positionMs = 41 * 60_000L))
        runCurrent()

        assertTrue(controller.state.value!!.isPlaying)
        assertEquals(SleepTimerState.Off, timer.state.value)
    }
}
