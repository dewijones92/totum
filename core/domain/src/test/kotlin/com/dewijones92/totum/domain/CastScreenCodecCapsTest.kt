package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastScreenCodecCapsTest {

    private val lg = CastScreen.of("OLED65C24LA")

    @Test
    fun `an LG model takes VP9 and HEVC to 2160p, H264 only to 1080p, and never AV1`() {
        assertTrue(lg.canDecode("vp09.00.50.08", 2160))
        assertTrue(lg.canDecode("hvc1.2.4.L153", 2160))
        assertTrue(lg.canDecode("avc1.640028", 1080))
        assertFalse(lg.canDecode("avc1.640033", 1440))
        assertFalse(lg.canDecode("avc1.640033", 2160))
        assertFalse(lg.canDecode("av01.0.12M.08", 480))
        assertFalse(lg.canDecode("av01.0.12M.08", 2160))
    }

    @Test
    fun `the per-codec cap is the lower of the codec's own and the screen's`() {
        assertEquals(1080, lg.maxHeightOf(VideoCodecFamily.AVC))
        assertEquals(2160, lg.maxHeightOf(VideoCodecFamily.VP9))
        assertEquals(1080, CastScreen.of("Chromecast Ultra").maxHeightOf(VideoCodecFamily.VP9))
    }

    @Test
    fun `the TV's best height follows each codec's own cap`() {
        assertEquals(1440, lg.bestOf(listOf("avc1.640033" to 2160, "vp09.00.40.08" to 1440)))
        assertEquals(1080, lg.bestOf(listOf("avc1.640028" to 1080, "av01.0.12M.08" to 2160)))
    }

    @Test
    fun `a codec the ranking does not know is not refused`() {
        assertTrue(lg.canDecode("vp08.00.41.08", 2160))
        assertTrue(lg.canDecode(null, 2160))
    }

    @Test
    fun `with no height named the codec alone decides`() {
        assertTrue(lg.canDecode("avc1.640028", null))
        assertFalse(lg.canDecode("av01.0.12M.08", null))
    }

    @Test
    fun `the ranking puts AV1, then VP9, then HEVC, then H264, then anything else`() {
        val ranked = listOf("avc1", "mystery", "hvc1", "vp09", "av01").sortedBy { CastScreen.rank(it) }

        assertEquals(listOf("av01", "vp09", "hvc1", "avc1", "mystery"), ranked)
    }

    @Test
    fun `the screen's own preference is the shared ranking`() {
        assertEquals(CastScreen.rank("vp09"), lg.preference("vp09"))
        assertTrue(lg.preference("vp09") < lg.preference("avc1"))
    }

    @Test
    fun `a Kodi decodes what we know Kodi decodes, and is sent H264 first where there is a choice`() {
        val kodi = CastScreen.of("Kodi")

        assertEquals(CastScreen.kodi("Kodi").codecs, kodi.codecs)
        assertTrue(kodi.canDecode("hvc1.1.6.L150.90", 2160))
        assertTrue(kodi.canDecode("avc1.640028", 1080))
        assertFalse(kodi.canDecode("avc1.640033", 2160))
        assertTrue(kodi.preference("avc1") < kodi.preference("hvc1"))
        assertFalse(kodi.known)
    }

    @Test
    fun `webOS and Chromecast Ultra are recognised, anything else is an assumed plain screen`() {
        val webos = CastScreen.of("webOS TV OLED")
        assertTrue(webos.known)
        assertEquals(2160, webos.maxHeight)

        val ultra = CastScreen.of("Chromecast Ultra")
        assertTrue(ultra.known)
        assertEquals(1080, ultra.maxHeight)
        assertTrue(ultra.canDecode("hvc1.2.4.L120", 1080))

        val unknown = CastScreen.of("Some Cast box")
        assertFalse(unknown.known)
        assertEquals(1080, unknown.maxHeight)
        assertFalse(unknown.canDecode("hvc1.2.4.L120", 720))
        assertTrue(unknown.canDecode("avc1.640028", 1080))
        assertTrue(unknown.label.endsWith(", assumed)"))
    }

    @Test
    fun `no model name at all is an unknown device, not a failure`() {
        val none = CastScreen.of(null)

        assertEquals("unknown Cast device", none.model)
        assertFalse(none.known)
    }

    @Test
    fun `a model nobody has measured prefers H264, then the rest, so a generic Chromecast gets the safest picture`() {
        val generic = CastScreen.of("Chromecast")

        assertFalse(generic.known)
        assertTrue(generic.preference("avc1.640028") < generic.preference("vp09.00.40.08"))
        assertTrue(generic.preference("hvc1.1.6.L93") < generic.preference("vp09.00.40.08"))
    }

    @Test
    fun `the measured TVs keep VP9 ahead of H264`() {
        listOf("OLED65C24LA", "Chromecast Ultra").map(CastScreen::of).forEach { screen ->
            assertTrue(screen.model, screen.preference("vp09.00.40.08") < screen.preference("avc1.640028"))
        }
    }

    @Test
    fun `a screen can be told a codec was refused, but is never left with none`() {
        val generic = CastScreen.of("Chromecast")

        val withoutVp9 = generic.without(setOf(VideoCodecFamily.VP9))
        assertFalse(withoutVp9.canDecode("vp09.00.40.08", 720))
        assertTrue(withoutVp9.canDecode("avc1.640028", 720))
        assertEquals(generic, generic.without(setOf(VideoCodecFamily.VP9, VideoCodecFamily.AVC)))
    }

    @Test
    fun `every codec has a plain name for the strip`() {
        assertEquals(
            listOf("H.264", "HEVC", "VP9", "VP8", "AV1"),
            listOf(
                VideoCodecFamily.AVC,
                VideoCodecFamily.HEVC,
                VideoCodecFamily.VP9,
                VideoCodecFamily.VP8,
                VideoCodecFamily.AV1,
            ).map { it.plainName },
        )
    }
}
