package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PictureHeightNameTest {

    @Test
    fun `a film with its black bars cut off keeps the name of its picture`() {
        assertEquals("1080p", pictureHeightName(1040))
        assertEquals("1080p", pictureHeightName(1026))
        assertEquals("720p", pictureHeightName(692))
        assertEquals("2160p", pictureHeightName(2076))
        assertEquals("360p", pictureHeightName(352))
    }

    @Test
    fun `a standard height is itself`() {
        listOf(144, 240, 360, 480, 576, 720, 1080, 1440, 2160).forEach {
            assertEquals("${it}p", pictureHeightName(it))
        }
    }

    @Test
    fun `a file is never more than 5 percent below the height in its name`() {
        assertEquals("1025p", pictureHeightName(1025))
        assertEquals("804p", pictureHeightName(804))
        (1..4_320).forEach { height ->
            val said = pictureHeightName(height).removeSuffix("p").toInt()
            assertEquals("$height was called ${said}p", true, said >= height && height * 100 >= said * 95)
        }
    }

    @Test
    fun `an upright video is not called a bigger one`() {
        listOf(640, 854, 1280, 1920).forEach { assertEquals("${it}p", pictureHeightName(it)) }
    }

    @Test
    fun `the name is the same with a codec after it`() {
        assertEquals("1080p · AVC", QualityLabel(1040, VideoCodecFamily.AVC).text)
        assertEquals("1080p", QualityLabel(1040, null).text)
    }
}
