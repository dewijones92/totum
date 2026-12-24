package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.Chapter
import com.dewijones92.totum.domain.MediaItemId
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
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerWhileBufferingTest {

    private val controller = FakePlaybackController()

    private fun playing(id: String = "ep", positionMs: Long = 0) = PlaybackState(
        itemId = MediaItemId(id),
        title = id,
        artist = null,
        artworkUrl = null,
        isPlaying = true,
        positionMs = positionMs,
        durationMs = 60 * 60_000L,
        speed = 1f,
        wantsToPlay = true,
        chapters = listOf(Chapter(0.minutes, "Intro"), Chapter(10.minutes, "Middle"), Chapter(40.minutes, "End")),
    )

    private fun buffering(id: String = "ep", positionMs: Long = 0) =
        playing(id, positionMs).copy(isPlaying = false, isBuffering = true)

    private fun TestScope.timer() = SleepTimer(controller, backgroundScope)

    private fun assertStopped(timer: SleepTimer) {
        assertFalse("the stream plays on once it has buffered", controller.state.value!!.wantsToPlay)
        assertEquals(SleepTimerState.Off, timer.state.value)
    }

    @Test
    fun `a countdown that ends while the stream buffers stops it`() = runTest {
        controller.emitState(buffering())
        val timer = timer()
        timer.start(5.seconds)

        advanceTimeBy(6_000)
        runCurrent()

        assertStopped(timer)
    }

    @Test
    fun `a chapter that ends while the stream buffers stops it`() = runTest {
        controller.emitState(playing(positionMs = 12 * 60_000L))
        val timer = timer()
        timer.stopAtEndOfChapter()
        runCurrent()

        controller.emitState(buffering(positionMs = 40 * 60_000L + 300))
        runCurrent()

        assertStopped(timer)
    }

    @Test
    fun `moving off the chapter's item stops the next one while it still buffers`() = runTest {
        controller.emitState(playing(positionMs = 12 * 60_000L))
        val timer = timer()
        timer.stopAtEndOfChapter()
        runCurrent()

        controller.emitState(buffering(id = "elsewhere"))
        runCurrent()

        assertStopped(timer)
    }

    @Test
    fun `moving off the last item stops the next one while it still buffers`() = runTest {
        controller.emitState(playing())
        val timer = timer()
        timer.stopAfterCurrentItem()
        runCurrent()

        controller.emitState(buffering(id = "elsewhere"))
        runCurrent()

        assertStopped(timer)
    }

    @Test
    fun `a countdown that ends on a paused item leaves it paused`() = runTest {
        controller.emitState(playing().copy(isPlaying = false, wantsToPlay = false))
        val timer = timer()
        timer.start(5.seconds)

        advanceTimeBy(6_000)
        runCurrent()

        assertStopped(timer)
        assertFalse(controller.state.value!!.isPlaying)
    }

    @Test
    fun `a countdown that ends on a finished item does not touch it`() = runTest {
        controller.emitState(playing())
        controller.endCurrent()
        val timer = timer()
        timer.start(5.seconds)

        advanceTimeBy(6_000)
        runCurrent()

        assertTrue(controller.state.value!!.wantsToPlay)
        assertEquals(SleepTimerState.Off, timer.state.value)
    }
}
