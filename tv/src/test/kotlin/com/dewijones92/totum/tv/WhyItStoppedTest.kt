package com.dewijones92.totum.tv

import androidx.media3.common.PlaybackException
import com.dewijones92.totum.playback.cast.tv.TvFailure.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class WhyItStoppedTest {
    @Test
    fun `a phone that does not answer is told apart from one that stops in the middle and one that has no such file`() {
        val lost = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED

        assertEquals(Kind.NOT_REACHED, kindOf(lost, begun = false, mimeType = null))
        assertEquals(Kind.BROKE_OFF, kindOf(lost, begun = true, mimeType = null))
        assertEquals(Kind.NOT_THERE, kindOf(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, true, null))
    }

    @Test
    fun `a file that makes no sense is the file's fault`() {
        assertEquals(Kind.FILE, kindOf(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, false, null))
        assertEquals(Kind.FILE, kindOf(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, true, null))
    }

    @Test
    fun `no decoder is told apart from a decoder that gives up`() {
        val none = PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED

        assertEquals(Kind.PICTURE, kindOf(none, false, "video/hevc"))
        assertEquals(Kind.SOUND, kindOf(none, false, "audio/vnd.dts"))
        assertEquals(Kind.DECODER, kindOf(PlaybackException.ERROR_CODE_DECODING_FAILED, true, "video/hevc"))
    }

    @Test
    fun `anything else is passed on as it is`() {
        assertEquals(Kind.OTHER, kindOf(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, true, "audio/mp4a-latm"))
        assertEquals(Kind.OTHER, kindOf(PlaybackException.ERROR_CODE_UNSPECIFIED, false, null))
    }
}
