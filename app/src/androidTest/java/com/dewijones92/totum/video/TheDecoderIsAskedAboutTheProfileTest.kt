package com.dewijones92.totum.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TheDecoderIsAskedAboutTheProfileTest {

    private val codecs = PlatformVideoCodecSupport()

    @Test
    fun a10BitFilmIsTakenOnlyWhereADecoderDeclares10Bit() {
        assertEquals(decodesTenBitHevc(), codecs.canDecode("hvc1.2.4.L93.B0", 1280, 720))
    }

    @Test
    fun everydayPicturesAndUnknownOnesAreStillTaken() {
        listOf("avc1.42001f", "avc1.4d401f", "avc1.640028", "hvc1.1.6.L93.B0", "vp09.00.31.08", "vp9", "h264", "mpeg4")
            .forEach { assertTrue(it, codecs.canDecode(it, 1280, 720)) }
    }
}
