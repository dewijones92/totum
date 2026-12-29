package com.dewijones92.totum.clock

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.reminders.kit.SoundRoom
import org.junit.Assert.assertEquals
import org.junit.Test

class LoweredPlaybackTest {
    private val playback = FakePlaybackController()
    private val asked = mutableListOf<String>()
    private val otherApps = object : SoundRoom {
        override fun take() {
            asked += "take"
        }

        override fun giveBack() {
            asked += "give back"
        }
    }
    private val room = LoweredPlayback(playback, otherApps)

    private fun playing(castTo: String? = null, plays: Boolean = true) = playback.emitState(
        PlaybackState(
            itemId = MediaItemId("episode"),
            title = "An episode",
            artist = null,
            artworkUrl = null,
            isPlaying = plays,
            positionMs = 0,
            durationMs = 60_000,
            speed = 1f,
            onCastDevice = castTo != null,
            castDeviceName = castTo,
        ),
    )

    @Test
    fun `what plays here is lowered and never paused, and comes back to its old loudness`() {
        playing()
        room.take()
        room.take()
        room.giveBack()
        room.giveBack()
        assertEquals(listOf(LoweredPlayback.LOWERED, LoweredPlayback.FULL), playback.fadeLevels)
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `with nothing of ours here, other apps are asked and given back`() {
        playing(castTo = "a TV")
        room.take()
        room.giveBack()
        playing(plays = false)
        room.take()
        room.giveBack()
        assertEquals(listOf("take", "give back", "take", "give back"), asked)
        assertEquals(emptyList<Float>(), playback.fadeLevels)
    }

    @Test
    fun `an episode that ends during the sound still gives its loudness back`() {
        playing()
        room.take()
        playing(plays = false)
        room.giveBack()
        assertEquals(LoweredPlayback.FULL, playback.fadeLevels.last())
    }
}
