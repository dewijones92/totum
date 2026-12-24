package com.dewijones92.totum.playback

import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class ATransportStreamPlaysTest {

    @Test
    fun aRecordingInATransportStreamPlaysItsPictureAndSoundToTheEnd() {
        val played = PlayedAsset.toTheEnd("recording.ts")

        assertEquals(null, played.error)
        assertTrue(played.toString(), played.positionMs >= PLAYED_TO_MS)
        assertTrue(played.toString(), played.framesShown >= FRAMES)
        assertEquals("audio/mp4a-latm", played.soundDecoded)
    }

    private companion object {
        const val PLAYED_TO_MS = 4_500L
        const val FRAMES = 25
    }
}
