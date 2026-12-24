package com.dewijones92.totum.video

import com.dewijones92.totum.domain.VideoProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhatThisDeviceCannotShowTest {

    private val tablet = VideoCodecSupport { codec, _, height ->
        height == null || height <= if (VideoProfile.of(codec) == VideoProfile.HEVC_MAIN_10) 1080 else 2160
    }

    @Test
    fun `a 10-bit film taller than the device takes in 10-bit is named with how far it reaches`() {
        assertEquals(
            PictureLimit("HEVC 10-bit", 3840, 2160, 1080),
            tablet.limitOn("hvc1.2.4.L150", 3840, 2160),
        )
    }

    @Test
    fun `the same size in 8-bit, or a smaller one in 10-bit, is no problem`() {
        assertNull(tablet.limitOn("hvc1.1.6.L150", 3840, 2160))
        assertNull(tablet.limitOn("hvc1.2.4.L120", 1920, 1080))
    }

    @Test
    fun `anything not known is not a problem`() {
        assertNull(tablet.limitOn(null, 3840, 2160))
        assertNull(tablet.limitOn("mpeg4", 3840, 2160))
        assertNull(tablet.limitOn("hvc1.2.4.L150", null, null))
    }

    @Test
    fun `a device that takes no 10-bit at any size reaches nothing`() {
        val none = VideoCodecSupport { codec, _, _ -> VideoProfile.of(codec) == null }

        assertEquals(PictureLimit("AV1 10-bit", 1920, 1080, null), none.limitOn("av01.0.08M.10", 1920, 1080))
    }
}
