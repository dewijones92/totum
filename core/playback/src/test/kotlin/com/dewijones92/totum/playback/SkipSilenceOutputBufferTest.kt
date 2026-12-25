package com.dewijones92.totum.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink.AudioTrackBufferSizeProvider
import org.junit.Assert.assertEquals
import org.junit.Test

/** Media3 has changed before what its provider listens to, with no error: 1.11 would have made the second a half. */
class SkipSilenceOutputBufferTest {

    @Test
    fun `cutting silence keeps a whole second of sound ready`() {
        assertEquals(SAMPLE_RATE * FRAME_BYTES, SkipSilenceOutputBuffer { true }.bytesForStereo())
    }

    @Test
    fun `without cutting the buffer is Media3's own`() {
        assertEquals(
            AudioTrackBufferSizeProvider.DEFAULT.bytesForStereo(),
            SkipSilenceOutputBuffer { false }.bytesForStereo(),
        )
    }

    private fun AudioTrackBufferSizeProvider.bytesForStereo(): Int = getBufferSizeInBytes(
        SMALLEST_BYTES,
        C.ENCODING_PCM_16BIT,
        DefaultAudioSink.OUTPUT_MODE_PCM,
        FRAME_BYTES,
        SAMPLE_RATE,
        Format.NO_VALUE,
        1.0,
    )

    private companion object {
        const val SAMPLE_RATE = 48_000
        const val FRAME_BYTES = 4
        const val SMALLEST_BYTES = 4_000
    }
}
