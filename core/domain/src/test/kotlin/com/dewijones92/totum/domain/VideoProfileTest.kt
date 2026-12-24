package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoProfileTest {

    @Test
    fun `a codec string names the profiles a plain decoder may lack`() {
        assertEquals(VideoProfile.HEVC_MAIN_10, VideoProfile.of("hvc1.2.4.L150.90"))
        assertEquals(VideoProfile.HEVC_RANGE_EXTENSIONS, VideoProfile.of("hev1.4.10.L120"))
        assertEquals(VideoProfile.AVC_HIGH_10, VideoProfile.of("avc1.6E0028"))
        assertEquals(VideoProfile.AVC_HIGH_422, VideoProfile.of("avc1.7A0028"))
        assertEquals(VideoProfile.AVC_HIGH_444, VideoProfile.of("avc1.F40028"))
        assertEquals(VideoProfile.VP9_10_BIT, VideoProfile.of("vp09.02.51.10.01.09.16.09.00"))
        assertEquals(VideoProfile.VP9_10_BIT, VideoProfile.of("vp9.2"))
        assertEquals(VideoProfile.VP9_12_BIT, VideoProfile.of("vp09.02.51.12"))
        assertEquals(VideoProfile.AV1_10_BIT, VideoProfile.of("av01.0.12M.10"))
        assertEquals(VideoProfile.AV1_12_BIT, VideoProfile.of("av01.2.12M.12"))
    }

    @Test
    fun `an everyday 8-bit profile, a bare codec name and anything unknown name none`() {
        listOf("hvc1.1.6.L120.90", "avc1.640028", "vp09.00.50.08", "av01.0.08M.08", "hevc", "vp9", "vp8", "xyz", null)
            .forEach { assertNull(it, VideoProfile.of(it)) }
    }

    @Test
    fun `the level reads the way the standard writes it`() {
        assertEquals("5.0", videoLevelOf("hvc1.2.4.L150.90"))
        assertEquals("4.1", videoLevelOf("hvc1.2.4.L123"))
        assertEquals("4.0", videoLevelOf("avc1.640028"))
        assertEquals("5.1", videoLevelOf("vp09.02.51.10"))
        assertEquals("4.0", videoLevelOf("av01.0.08M.10"))
        assertEquals("5.1", videoLevelOf("av01.0.13M.10"))
        listOf("hevc", "avc1", "hvc1.2.4", "vp8", null).forEach { assertNull(it, videoLevelOf(it)) }
    }

    @Test
    fun `the words are the family and what is special about it`() {
        assertEquals("HEVC 10-bit", videoWordsOf("hvc1.2.4.L150.90"))
        assertEquals("H.264", videoWordsOf("avc1.640028"))
        assertNull(videoWordsOf("mpeg4"))
    }
}
