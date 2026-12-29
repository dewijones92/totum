package com.dewijones92.totum.cast

import com.dewijones92.totum.cast.AfterTheMove.NOTHING
import com.dewijones92.totum.cast.AfterTheMove.REPLAY
import com.dewijones92.totum.cast.AfterTheMove.REPLAY_UNLESS_RIGHT
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.playback.WentAway
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AfterTheMoveTest {

    private val video = PlaybackState(
        itemId = MediaItemId("one"),
        title = "Tin boat",
        artist = null,
        artworkUrl = null,
        kind = MediaKind.VIDEO,
        isPlaying = true,
        positionMs = 5_000,
        durationMs = 60_000,
        speed = 1f,
    )
    private val sound = video.copy(kind = MediaKind.PODCAST)

    /** To a TV, to a TV from the page's other file, and back to the phone. */
    private fun answers(state: PlaybackState) = listOf(
        afterTheMove(state, onTv = true, otherFile = false),
        afterTheMove(state, onTv = true, otherFile = true),
        afterTheMove(state, onTv = false, otherFile = true),
    )

    @Test
    fun `a song from the page's other file is always replayed for a TV, and the rest is as it was`() {
        assertEquals(listOf(REPLAY_UNLESS_RIGHT, REPLAY, REPLAY), answers(video))
        assertEquals(listOf(NOTHING, REPLAY, NOTHING), answers(sound))
        assertEquals(listOf(NOTHING, NOTHING, NOTHING), answers(video.copy(hasEnded = true)))
        assertEquals(listOf(NOTHING, NOTHING, NOTHING), answers(sound.copy(hasEnded = true)))
        assertEquals(NOTHING, afterTheMove(video.copy(live = true), onTv = true, otherFile = false))
    }

    @Test
    fun `a Chromecast's session that ends while another device plays moves nothing`() {
        val others = SendWay.entries - setOf(SendWay.CHROMECAST, SendWay.UNKNOWN)
        assertEquals(others, SendWay.entries.filter { anotherDeviceHas(PlaysOn("A test TV", true, it)) })
        assertFalse("the phone has it", anotherDeviceHas(null))

        val stillThere = video.copy(onCastDevice = true)
        assertEquals("it never came to the phone", NOTHING, afterTheMove(stillThere, onTv = false, otherFile = true))
    }

    /** What is said of a Chromecast's session that ended, when the service names [then] only 100 ms later. */
    private fun leftFor(then: PlaysOn?) = runTest {
        val playsOn = MutableStateFlow<PlaysOn?>(PlaysOn("A test TV", true, SendWay.CHROMECAST))
        val left = async { leftForAnotherDevice(playsOn) }
        delay(100)
        assertFalse("it waits for that word", left.isCompleted)
        playsOn.value = then
        assertEquals(then?.way == SendWay.DLNA, left.await())
        assertEquals("known already", left.await(), leftForAnotherDevice(playsOn))
    }

    @Test
    fun `a session's end moves nothing for another device, whichever of the two is heard first`() {
        leftFor(PlaysOn("Another test TV", true, SendWay.DLNA))
        leftFor(null)
    }

    @Test
    fun `a session's end does not wait for ever for a service that says nothing`() = runTest {
        assertFalse(leftForAnotherDevice(MutableStateFlow(PlaysOn("A test TV", true, SendWay.CHROMECAST))))
    }

    @Test
    fun `what a TV had when it went away by itself is replayed paused, at the place that was heard`() {
        val gone = WentAway("A test TV", video.itemId, atMs = 4_000, wasOver = false, count = 1)

        val waits = asItWaits(video, gone)
        assertEquals(listOf(false, false, 4_000L), listOf(waits?.wantsToPlay, waits?.isPlaying, waits?.positionMs))
        assertEquals("one that was over does not start here", waits, asItWaits(video, gone.copy(wasOver = true)))
        assertEquals("the phone was chosen", video, asItWaits(video, gone = null))
        assertEquals("another item went away", video, asItWaits(video, gone.copy(itemId = MediaItemId("two"))))
        assertEquals(null, asItWaits(null, gone))
    }
}
