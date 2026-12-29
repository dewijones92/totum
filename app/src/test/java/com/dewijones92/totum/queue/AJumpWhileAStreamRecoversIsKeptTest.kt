package com.dewijones92.totum.queue

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.StreamFailure
import com.dewijones92.totum.playback.StreamFailure.Reason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Recovery takes the place when the stream fails, and may wait long for the network before it asks for any rescue. */
@OptIn(ExperimentalCoroutinesApi::class)
class AJumpWhileAStreamRecoversIsKeptTest : WithTheRealQueueAndRecovery() {

    init {
        homeHeight = null
        onItsSite()
    }

    private suspend fun TestScope.failsWithNoNetwork(at: Long = PLACE, plays: Int = 2, meanwhile: () -> Unit) {
        queue().playNow(video())
        settled()
        offline = true
        controller.failStream(StreamFailure(MediaItemId(ID), at, Reason.Unreachable))
        runCurrent()
        assertEquals("it did not wait for the network", 1, controller.played.size)
        meanwhile()
        offline = false
        settled()
        assertEquals("how often it was started", plays, controller.played.size)
    }

    @Test
    fun `it goes on where the person jumped to while there was no network`() = runTest {
        failsWithNoNetwork { controller.seekTo(LATER_PLACE) }

        assertEquals(LATER_PLACE, controller.lastStartPositionMs)
    }

    @Test
    fun `without a jump it goes on where it failed`() = runTest {
        failsWithNoNetwork {}

        assertEquals(PLACE, controller.lastStartPositionMs)
    }

    @Test
    fun `the next failure has a place of its own`() = runTest {
        failsWithNoNetwork { controller.seekTo(LATER_PLACE) }

        fails(NEAR_THE_START)

        assertEquals(NEAR_THE_START, controller.lastStartPositionMs)
    }

    /** SABR cannot begin in the middle: asked to, it could start from the top and lose the place that was jumped to. */
    @Test
    fun `SABR is not tried for a jump far ahead, though the stream failed at the start`() = runTest {
        sabrServes = true

        failsWithNoNetwork(at = 0) {
            controller.seekTo(LATER_PLACE)
            goneFromItsSite()
        }

        assertEquals("SABR was asked", emptyList<String>(), asked.filter { "SABR" in it })
        assertEquals("the next way was not", SOUND, controller.lastItem?.mediaUrl?.value)
        assertEquals(LATER_PLACE, controller.lastStartPositionMs)
    }

    @Test
    fun `SABR may be tried for a jump back to the start, though the stream failed far in`() = runTest {
        sabrServes = true

        // This rig's SABR says that it serves, and starts nothing.
        failsWithNoNetwork(plays = 1) {
            controller.seekTo(0)
            goneFromItsSite()
        }

        assertEquals(listOf("disk: false", "SABR: true"), asked)
    }
}
