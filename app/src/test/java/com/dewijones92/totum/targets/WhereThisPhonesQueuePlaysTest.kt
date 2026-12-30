package com.dewijones92.totum.targets

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhereThisPhonesQueuePlaysTest {

    private val controller = FakePlaybackController()

    @Test
    fun `played here, a picture is held to what this phone decodes`() {
        assertNull(controller.castTo())
        assertEquals(1080, controller.tallestWhereItPlays(here = 1080))
    }

    @Test
    fun `on Google Cast it is not, since the TV decodes it`() {
        controller.castDeviceFlow.value = "A Cast TV"

        assertEquals("A Cast TV", controller.castTo())
        assertNull(controller.tallestWhereItPlays(here = 1080))
    }

    @Test
    fun `nor on a DLNA, AirPlay or Totum TV device, which Google Cast knows nothing of`() {
        controller.nearbyDeviceFlow.value = "A nearby TV"

        assertEquals("A nearby TV", controller.castTo())
        assertNull(controller.tallestWhereItPlays(here = 1080))
    }

    @Test
    fun `nor on a device that has not given its name`() {
        controller.emitState(
            PlaybackState(
                itemId = MediaItemId("a"),
                title = "A film",
                artist = null,
                artworkUrl = null,
                isPlaying = true,
                positionMs = 0,
                durationMs = null,
                speed = 1f,
                onCastDevice = true,
            ),
        )

        assertEquals("the TV", controller.castTo())
        assertNull(controller.tallestWhereItPlays(here = 1080))
    }

    @Test
    fun `a phone whose reach is not known holds nothing back`() {
        assertNull(controller.tallestWhereItPlays(here = null))
    }
}
