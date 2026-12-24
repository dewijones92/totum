package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class DecoderFailureTest {

    @Test
    fun `a decoder that would not start is named with what it takes and why it stopped`() {
        val failure = DecoderFailure(
            decoder = "c2.example.hevc.decoder",
            hardware = true,
            profileLevels = listOf(1 to 1024, 1 to 4096, 2 to 1024),
            largest = 3840 to 2176,
            diagnostic = "androidx.media3.exoplayer.mediacodec.MediaCodecRenderer_neg_12",
            cause = "CodecException: no memory",
        )

        assertEquals(
            "decoder=c2.example.hevc.decoder (hardware) takes up to 3840x2176 profile/level=[1/4096, 2/1024] " +
                "diagnostic=androidx.media3.exoplayer.mediacodec.MediaCodecRenderer_neg_12 " +
                "cause=CodecException: no memory",
            failure.words,
        )
    }

    @Test
    fun `no decoder at all says so`() {
        assertEquals(
            "decoder=none was found takes up to an unknown size profile/level=[none declared] " +
                "diagnostic=none cause=none",
            DecoderFailure(null, null, emptyList(), null, null, null).words,
        )
    }
}
