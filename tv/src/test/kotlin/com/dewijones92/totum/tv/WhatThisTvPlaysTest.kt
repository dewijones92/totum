package com.dewijones92.totum.tv

import android.media.MediaCodecInfo.CodecProfileLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class WhatThisTvPlaysTest {
    @Test
    fun `a smaller size is worth a line only when it goes faster or deeper`() {
        val sizes = listOf(
            PictureSize(2160, 30, 8),
            PictureSize(1440, 30, 8),
            PictureSize(1080, 120, 8),
            PictureSize(720, 120, 8),
            PictureSize(480, 60, 10),
            PictureSize(480, 60, 10),
        )

        val left = listOf(PictureSize(2160, 30, 8), PictureSize(1080, 120, 8), PictureSize(480, 60, 10))
        assertEquals(left, onlyWhatAdds(sizes))
        assertEquals(emptyList<PictureSize>(), onlyWhatAdds(emptyList()))
    }

    @Test
    fun `ten bits are said only by the profile that has them`() {
        val main = CodecProfileLevel.HEVCProfileMain
        val mainTen = CodecProfileLevel.HEVCProfileMain10

        assertEquals(8, bitsOf("video/hevc", listOf(main)))
        assertEquals(10, bitsOf("video/hevc", listOf(main, mainTen)))
        assertEquals(10, bitsOf("video/avc", listOf(CodecProfileLevel.AVCProfileHigh10)))
        assertEquals(10, bitsOf("video/x-vnd.on2.vp9", listOf(CodecProfileLevel.VP9Profile2)))
        assertEquals(10, bitsOf("video/av01", listOf(CodecProfileLevel.AV1ProfileMain10)))
        assertEquals(8, bitsOf("video/mpeg2", listOf(mainTen)))
        assertEquals(8, bitsOf("video/hevc", emptyList()))
    }
}
