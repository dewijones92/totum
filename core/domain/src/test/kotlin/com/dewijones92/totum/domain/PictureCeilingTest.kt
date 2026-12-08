package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PictureCeilingTest {

    private val ladder = listOf(
        PictureRung(1080, 60),
        PictureRung(1080, 30),
        PictureRung(720, 60),
        PictureRung(720, 30),
        PictureRung(480, 30),
        PictureRung(360, 30),
    )

    @Test
    fun `a 60 frame picture steps to the same height at 30 frames first`() {
        assertEquals(PictureCeiling(1080, 30), PictureLadder.stepDown(ladder, PictureRung(1080, 60)))
    }

    @Test
    fun `a picture at 30 frames steps to the next lower height and keeps the frame cap it already had`() {
        val held = PictureCeiling(1080, 30)

        assertEquals(PictureCeiling(720, 30), PictureLadder.stepDown(ladder, PictureRung(1080, 30), held))
    }

    @Test
    fun `with no lower frame rate offered at that height it goes straight to the next lower height`() {
        val offered = listOf(PictureRung(1080, 60), PictureRung(720, 60), PictureRung(480, 30))

        assertEquals(PictureCeiling(720, null), PictureLadder.stepDown(offered, PictureRung(1080, 60)))
    }

    @Test
    fun `the next lower frame rate is the highest one below the playing rate`() {
        val offered = listOf(PictureRung(1080, 60), PictureRung(1080, 48), PictureRung(1080, 30))

        assertEquals(PictureCeiling(1080, 48), PictureLadder.stepDown(offered, PictureRung(1080, 60)))
    }

    @Test
    fun `an unknown frame rate is stepped by height only`() {
        val offered = listOf(PictureRung(1080, null), PictureRung(720, null))

        assertEquals(PictureCeiling(720, null), PictureLadder.stepDown(offered, PictureRung(1080, null)))
    }

    @Test
    fun `the whole ladder walks 1080p60, 1080p30, 720p30, 480p30, 360p30 and then stops`() {
        var playing = PictureRung(1080, 60)
        var held: PictureCeiling? = null
        val walked = mutableListOf<String>()
        while (true) {
            val next = PictureLadder.stepDown(ladder, playing, held) ?: break
            held = next
            playing = next.admits(ladder) { it }.maxWith(compareBy({ it.height }, { it.fps ?: 0 }))
            walked += playing.text
        }

        assertEquals(listOf("1080p30", "720p30", "480p30", "360p30"), walked)
    }

    @Test
    fun `nothing is lower than the lowest rung`() {
        assertNull(PictureLadder.stepDown(ladder, PictureRung(360, 30), PictureCeiling(360, 30)))
    }

    @Test
    fun `a ceiling admits only rungs at or under its height, and under its frame cap where the height has one`() {
        val admitted = PictureCeiling(1080, 30).admits(ladder) { it }

        assertEquals(
            listOf(PictureRung(1080, 30), PictureRung(720, 30), PictureRung(480, 30), PictureRung(360, 30)),
            admitted,
        )
    }

    @Test
    fun `a height that offers nothing within the frame cap keeps its lowest frame rate rather than vanishing`() {
        val offered = listOf(PictureRung(1080, 60), PictureRung(720, 60), PictureRung(720, 50))

        val admitted = PictureCeiling(1080, 30).admits(offered) { it }

        assertEquals(listOf(PictureRung(1080, 60), PictureRung(720, 50)), admitted)
    }

    @Test
    fun `a ceiling with no frame cap admits every frame rate at or under its height`() {
        val admitted = PictureCeiling(720, null).admits(ladder) { it }

        assertEquals(
            listOf(PictureRung(720, 60), PictureRung(720, 30), PictureRung(480, 30), PictureRung(360, 30)),
            admitted
        )
    }

    @Test
    fun `a height only step skips the frame rate rung and goes to the next lower height`() {
        assertEquals(
            PictureCeiling(720, null),
            PictureLadder.stepDown(ladder, PictureRung(1080, 60), heightOnly = true),
        )
    }

    @Test
    fun `a height only step at the lowest height has nowhere to go`() {
        assertNull(PictureLadder.stepDown(ladder, PictureRung(360, 30), heightOnly = true))
    }

    @Test
    fun `a ceiling is told as height then frames`() {
        assertEquals("1080p30", PictureCeiling(1080, 30).text)
        assertEquals("720p", PictureCeiling(720).text)
    }
}
