package com.dewijones92.totum.tv

import androidx.media3.common.PlaybackException
import com.dewijones92.totum.playback.cast.tv.TvFailure.Kind
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class WhyItStoppedTest {
    @Test
    fun `a phone that does not answer is told apart from one that stops in the middle and one that has no such file`() {
        val lost = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED

        assertEquals(Kind.NOT_REACHED, kindOf(lost, begun = false, mimeType = null))
        assertEquals(Kind.BROKE_OFF, kindOf(lost, begun = true, mimeType = null))
        assertEquals(Kind.NOT_THERE, kindOf(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, true, null))
    }

    @Test
    fun `a wait that runs out counts as no answer`() {
        val late = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT

        assertEquals(Kind.NOT_REACHED, kindOf(late, begun = false, mimeType = null))
        assertEquals(Kind.BROKE_OFF, kindOf(late, begun = true, mimeType = null))
    }

    @Test
    fun `an address the TV refuses itself is never the network's fault`() {
        val wrapped = IOException("while loading", NotFromThePhone("203.0.113.7"))

        listOf(true, false).forEach { begun ->
            assertEquals(
                Kind.NOT_FROM_THE_PHONE,
                kindOf(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, begun, null, wrapped),
            )
        }
    }

    @Test
    fun `the other troubles while fetching do not blame the Wi-Fi`() = listOf(
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
    ).forEach { code -> assertEquals("$code", Kind.OTHER, kindOf(code, false, null, IOException("no"))) }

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
    fun `protection is told apart from a missing decoder`() = listOf(
        PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
    ).forEach { code -> assertEquals("$code", Kind.PROTECTED, kindOf(code, false, "video/avc")) }

    @Test
    fun `anything else is passed on as it is`() {
        assertEquals(Kind.OTHER, kindOf(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, true, "audio/mp4a-latm"))
        assertEquals(Kind.OTHER, kindOf(PlaybackException.ERROR_CODE_UNSPECIFIED, false, null))
    }
}
