package com.dewijones92.totum.queue

import com.dewijones92.totum.data.network.LinkQuality
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayedFrom
import com.dewijones92.totum.domain.Refusal
import com.dewijones92.totum.playback.StreamFailure.Reason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A video whose copy at home is taller than this device decodes well.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ATallerCopyAtHomeIsTheLastWayLeftTest : WithTheRealQueueAndRecovery() {

    private fun assertItsSoundPlaysAndThatIsSaid(times: Int) {
        assertEquals("the picture is off", true, controller.lastAudioOnly)
        assertEquals(List(times) { true }, refused.map { it.soundPlays })
        assertTrue("a TV can be offered", refused.all { it.problem?.isPicture == true && it.item != null })
    }

    @Test
    fun `a video that has no stream any more plays from the copy at home, though it is taller than the limit here`() =
        runTest {
            val queue = queue()

            assertTrue(queue.playNow(video()))

            assertEquals(HOME to 1, settled())
            assertEquals("with its picture", false, controller.lastAudioOnly)
            assertEquals(MediaItemId(ID) to PlayedFrom.PI, queue.playedFrom.value)
            assertEquals("nobody is told that it would not", emptyList<RefusedTap>(), refused)
        }

    @Test
    fun `an upright copy whose longer side was kept as its height is still shown with its picture`() = runTest {
        homeHeight = 1920
        decodesAtAll = false

        assertTrue(queue().playNow(video()))

        assertEquals(HOME to 1, settled())
        assertEquals("with its picture", false, controller.lastAudioOnly)
        assertEquals("and nobody is told that it would not", emptyList<RefusedTap>(), refused)
    }

    @Test
    fun `a picture the player leaves out, with no error, is said too`() = runTest {
        queue().playNow(video())
        assertEquals(HOME to 1, settled())

        controller.leaveThePictureOut(CANNOT_SHOW)

        assertEquals(HOME to 2, settled())
        assertItsSoundPlaysAndThatIsSaid(times = 1)
        controller.leaveThePictureOut(CANNOT_SHOW)
        assertEquals("it does not go round", HOME to 2, settled())
        assertItsSoundPlaysAndThatIsSaid(times = 1)
    }

    @Test
    fun `Watch tries the picture of the copy at home again after its sound`() = runTest {
        val queue = queue()
        queue.playNow(video())
        settled()
        assertEquals(HOME to 2, failsHere())

        queue.wantsThePictureAgain(MediaItemId(ID))
        queue.replayCurrent(PLACE)

        assertEquals(HOME to 3, settled())
        assertEquals(false, controller.lastAudioOnly)
        assertEquals("and its sound follows again", HOME to 4, failsHere())
        assertEquals(true, controller.lastAudioOnly)
    }

    @Test
    fun `a decoder that fails on the copy at home leaves its sound, at the same place, once`() = runTest {
        queue().playNow(video())
        assertEquals(HOME to 1, settled())
        controller.seekTo(PLACE)

        assertEquals(HOME to 2, failsHere())
        assertEquals(PLACE, controller.lastStartPositionMs)
        assertItsSoundPlaysAndThatIsSaid(times = 1)

        controller.failToPlay(CANNOT_SHOW)
        assertEquals("the same failure told twice is one", HOME to 2, settled())
        assertItsSoundPlaysAndThatIsSaid(times = 1)
    }

    @Test
    fun `by auto-play too the queue goes on, with the sound of a copy it cannot show`() = runTest {
        onItsSite(BEFORE)
        onItsSite(AFTER)
        queue().playAll(listOf(video(BEFORE), video(), video(AFTER)))
        assertEquals(streamOf(BEFORE), settled().first)

        controller.endCurrent()
        assertEquals(HOME, settled().first)
        assertEquals("with its picture first", false, controller.lastAudioOnly)
        failsHere()
        assertItsSoundPlaysAndThatIsSaid(times = 1)

        controller.endCurrent()
        assertEquals(streamOf(AFTER), settled().first)
    }

    @Test
    fun `near the start SABR goes before the taller copy`() = runTest {
        onItsSite()
        sabrServes = true

        givenUpOnTheStream(NEAR_THE_START)

        assertEquals(listOf("disk: false", "SABR: true"), asked)
    }

    @Test
    fun `a copy this device can show comes after every other picture and before the sound alone`() = runTest {
        onItsSite()
        link = LinkQuality.WEAK

        assertEquals(HOME to 3, givenUpOnTheStream(NEAR_THE_START))

        assertEquals(
            listOf("disk: false", "one lower: false", "SABR: false", "whole file: false", "taller copy: true"),
            asked,
        )
        assertEquals(NEAR_THE_START, controller.lastStartPositionMs)
        assertEquals(false, controller.lastAudioOnly)
    }

    @Test
    fun `it is given up on in its turn for the stream's own sound, and does not come back`() = runTest {
        onItsSite()
        val queue = queue()
        assertEquals(HOME to 3, givenUpOnTheStream(queue = queue))

        assertEquals("one fault does not end it", HOME to 4, fails())
        asked.clear()
        assertEquals("it was tried, so the sound of the stream is next", SOUND to 5, fails())

        assertEquals(listOf("disk: false", "whole file: false", "taller copy: false", "sound: true"), asked)
        assertEquals(PLACE, controller.lastStartPositionMs)
        assertEquals(MediaItemId(ID) to PlayedFrom.STREAM, queue.playedFrom.value)
        assertEquals("the sound is replayed, not the copy at home", SOUND to 6, fails())
        assertEquals("nothing goes round", SOUND to 6, fails())
        assertEquals(1, movedOn)
    }

    @Test
    fun `a server at home that does not answer is not waited for again and again`() = runTest {
        onItsSite()
        assertEquals(HOME to 3, givenUpOnTheStream())

        assertEquals(HOME to 4, fails(reason = Reason.Unreachable))
        assertEquals(SOUND to 5, fails(reason = Reason.Unreachable))
    }

    @Test
    fun `a copy this device cannot show comes after the stream's own sound`() = runTest {
        onItsSite()
        decodesAtAll = false

        assertEquals(SOUND to 3, givenUpOnTheStream())

        assertEquals(
            listOf("disk: false", "whole file: false", "taller copy: false", "sound: true"),
            asked,
        )
    }

    @Test
    fun `with no sound of its own in the stream, a copy it probably cannot show is tried last`() = runTest {
        onItsSite(withItsSoundAlone = false)
        decodesAtAll = false

        assertEquals(HOME to 3, givenUpOnTheStream())

        assertEquals(
            listOf("disk: false", "whole file: false") +
                listOf("taller copy: false", "sound: false", "taller copy, after the sound: true"),
            asked,
        )
        assertEquals(PLACE, controller.lastStartPositionMs)
        assertEquals("with its picture", false, controller.lastAudioOnly)

        assertEquals(HOME to 4, failsHere())
        assertItsSoundPlaysAndThatIsSaid(times = 1)

        assertEquals(HOME to 5, fails())
        assertEquals("the stream is asked once more, without its picture", STREAM to 6, fails())
        assertEquals(true, controller.lastAudioOnly)
        assertEquals(STREAM to 7, fails())
        assertEquals("then the queue moves on", STREAM to 7, fails())
        assertEquals(1, movedOn)
    }

    @Test
    fun `when rescues that start and fail are used up, what was not tried still is, each once`() = runTest {
        onItsSite()
        sabrServes = true
        givenUpOnTheStream(NEAR_THE_START)
        repeat(3) { fails(NEAR_THE_START) }
        assertEquals(2, asked.count { it == "SABR: true" })
        asked.clear()

        assertEquals(HOME to 5, fails(NEAR_THE_START))

        assertEquals(listOf("disk: false", "whole file: false", "taller copy: true"), asked)
        assertEquals(HOME to 6, fails(NEAR_THE_START))
        assertEquals("then the sound", SOUND to 7, fails(NEAR_THE_START))
        assertEquals(SOUND to 8, fails(NEAR_THE_START))
        assertEquals(0, movedOn)
        assertEquals("then the queue moves on", SOUND to 8, fails(NEAR_THE_START))
        assertEquals(1, movedOn)
    }

    @Test
    fun `one that fits this device was the first choice, so with no stream it does not come back`() = runTest {
        homeHeight = 1080
        queue().playNow(video())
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
}
