package com.dewijones92.totum.playback.cast.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AirPlayFeaturesTest {

    @Test
    fun `featureBits parses single word and unpadded two-word LG features`() {
        assertEquals(0x1FL, AirPlayFeatures.featureBits("0x1F"))
        assertEquals(
            (0x38BCF46L shl 32) or 0x7F8AD0L,
            AirPlayFeatures.featureBits("0x7F8AD0,0x38BCF46"),
        )
        assertEquals(
            (0xB8BCF46L shl 32) or 0x7F8AD0L,
            AirPlayFeatures.featureBits("0x7F8AD0,0xB8BCF46"),
        )
        assertNull(AirPlayFeatures.featureBits(null))
        assertNull(AirPlayFeatures.featureBits(""))
        assertNull(AirPlayFeatures.featureBits("not hex"))
        assertNull(AirPlayFeatures.featureBits("0x1,0x2,0x3"))
    }

    @Test
    fun `videoSupport, takesVideo, and routeName match airplay_helper rules`() {
        assertEquals(false to true, AirPlayFeatures.videoSupport("0x7F8AD0,0x38BCF46"))
        assertEquals(false to true, AirPlayFeatures.videoSupport("0x7F8AD0,0xB8BCF46"))
        assertEquals(false to true, AirPlayFeatures.videoSupport("0x0,0x20000"))
        assertEquals(true to true, AirPlayFeatures.videoSupport("0x1,0x20000"))
        assertEquals(false to false, AirPlayFeatures.videoSupport("0x7F8AD0"))
        assertNull(AirPlayFeatures.videoSupport("not-hex"))

        assertEquals(true, AirPlayFeatures.takesVideo("0x7F8AD0,0x38BCF46"))
        assertEquals(true, AirPlayFeatures.takesVideo("0x4A7FDFD5,0x3C155FDE"))
        assertEquals(false, AirPlayFeatures.takesVideo("0x4A7FDFD4,0x3C155FDE"))
        assertNull(AirPlayFeatures.takesVideo(null))

        assertEquals("video-v2", AirPlayFeatures.routeName("0x7F8AD0,0x38BCF46"))
        assertEquals("video-v1", AirPlayFeatures.routeName("0x4A7FDFD5,0x3C155FDE"))
        assertEquals("video-v1", AirPlayFeatures.routeName("0x1,0x20000"))
        assertEquals("no-video", AirPlayFeatures.routeName("0x4A7FDFD4,0x3C155FDE"))
        assertEquals("unknown", AirPlayFeatures.routeName(null))
        assertEquals("unknown", AirPlayFeatures.routeName("garbage"))
    }

    @Test
    fun `requiresPairing detects PIN, one-time pairing, and HomeKit pairing flags`() {
        assertFalse(AirPlayFeatures.requiresPairing(null))
        assertFalse(AirPlayFeatures.requiresPairing(""))
        assertFalse(AirPlayFeatures.requiresPairing("0x0"))
        assertFalse(AirPlayFeatures.requiresPairing("0x44"))
        assertFalse(AirPlayFeatures.requiresPairing("not-a-number"))

        assertTrue(AirPlayFeatures.requiresPairing("0x8"))
        assertTrue(AirPlayFeatures.requiresPairing("0x80"))
        assertTrue(AirPlayFeatures.requiresPairing("0x100"))
        assertTrue(AirPlayFeatures.requiresPairing("0x244"))
        assertTrue(AirPlayFeatures.requiresPairing("580")) // 0x244 in decimal
    }
}
