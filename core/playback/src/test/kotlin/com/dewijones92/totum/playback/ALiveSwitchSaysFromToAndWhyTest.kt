package com.dewijones92.totum.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.domain.PictureRung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class ALiveSwitchSaysFromToAndWhyTest {

    @Test
    fun `a switch on a live item names both renditions and the player's reason`() {
        val line = VideoSwitchLine.of(
            "vp9 426x240 @30fps 121kbps",
            "vp9 1920x1080 @60fps 4816kbps",
            C.SELECTION_REASON_ADAPTIVE,
            true,
        )

        assertTrue(line, "live video switch" in line)
        assertTrue(line, "from [vp9 426x240 @30fps 121kbps] to [vp9 1920x1080 @60fps 4816kbps]" in line)
        assertTrue(line, "adaptive: the player judged the link" in line)
    }

    @Test
    fun `an ordinary item's switch is not called live`() {
        val line = VideoSwitchLine.of("a", "b", C.SELECTION_REASON_MANUAL, false)

        assertTrue(line, "live" !in line.substringBefore("video switch"))
        assertTrue(line, "manual" in line)
    }

    @Test
    fun `a pin asks the player for exactly that height and no faster frame rate`() {
        val constraints = PicturePinning.constraintsFor(PictureRung(1080, 60))

        assertEquals(VideoConstraints(minHeight = 1080, maxHeight = 1080, maxFps = 60), constraints)
    }

    @Test
    fun `a pin with no stated frame rate leaves the frame rate unconstrained`() {
        assertEquals(Int.MAX_VALUE, PicturePinning.constraintsFor(PictureRung(720))?.maxFps)
    }

    @Test
    fun `no pin means no constraints, so one item's pin cannot leak into the next`() {
        assertNull(PicturePinning.constraintsFor(null))
        assertTrue(PicturePinning.describe(null).startsWith("no pin"))
    }

    @Test
    fun `a pin survives the trip through the media item's extras`() {
        assertEquals(PictureRung(1080, 60), PicturePinning.decode(PicturePinning.encode(PictureRung(1080, 60))))
        assertEquals(PictureRung(480, null), PicturePinning.decode(PicturePinning.encode(PictureRung(480))))
        assertNull(PicturePinning.decode(null))
        assertNull(PicturePinning.decode("garbage"))
    }
}
