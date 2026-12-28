package com.dewijones92.totum.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class WhichPictureTracksAreTriedTest {

    private fun track(mimeType: String, support: Int) = Tracks.Group(
        TrackGroup(Format.Builder().setSampleMimeType(mimeType).build()),
        false,
        intArrayOf(support),
        booleanArrayOf(false),
    )

    @Test
    fun aPictureBeyondWhatADecoderPromisesIsTriedAndOneWithNoDecoderIsNot() {
        val tracks = Tracks(
            listOf(
                track("audio/mp4a-latm", C.FORMAT_HANDLED),
                track("video/avc", C.FORMAT_HANDLED),
                track("video/av01", C.FORMAT_EXCEEDS_CAPABILITIES),
                track("video/x-vnd.on2.vp9", C.FORMAT_UNSUPPORTED_SUBTYPE),
            ),
        )

        assertEquals(
            listOf("video/avc" to true, "video/av01" to true, "video/x-vnd.on2.vp9" to false),
            tracks.pictureTracksSeen().map { it.mimeType to it.tried },
        )
    }
}
