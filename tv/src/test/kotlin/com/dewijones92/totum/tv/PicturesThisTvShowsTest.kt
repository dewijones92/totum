package com.dewijones92.totum.tv

import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.VideoCodecFamily.AV1
import com.dewijones92.totum.domain.VideoCodecFamily.AVC
import com.dewijones92.totum.domain.VideoCodecFamily.HEVC
import org.junit.Assert.assertEquals
import org.junit.Test

class PicturesThisTvShowsTest {
    private fun decoder(family: VideoCodecFamily, upTo: Int, hardware: Boolean) =
        PictureDecoder(family, "a decoder", hardware) { width, height -> width % 2 == 0 && height <= upTo }

    @Test
    fun `a decoder in software promises nothing, however tall it says it goes`() {
        val said = picturesPlayedWell(
            listOf(
                decoder(AVC, 1080, hardware = true),
                decoder(AVC, 2160, hardware = false),
                decoder(AV1, 2160, hardware = false),
            ),
        )

        assertEquals("AVC:1080", said)
    }

    @Test
    fun `each kind goes as high as its best hardware`() {
        val said = picturesPlayedWell(
            listOf(
                decoder(HEVC, 1080, hardware = true),
                decoder(HEVC, 2160, hardware = true),
                decoder(AVC, 480, hardware = true),
            ),
        )

        assertEquals(setOf("AVC:480", "HEVC:2160"), said.split('+').toSet())
    }

    @Test
    fun `a TV with no hardware for pictures asks for a small one, because silence would mean as tall as its panel`() {
        assertEquals("AVC:480", picturesPlayedWell(listOf(decoder(AVC, 2160, hardware = false))))
        assertEquals("AVC:480", picturesPlayedWell(emptyList()))
    }
}
