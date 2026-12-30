package com.dewijones92.totum.support

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureWithTheSoundTest {

    private fun leftOut(count: Int) =
        "video frame at 16333ms dropped, not drawn: it is in a pause already cut (position=16872ms, cut still to " +
            "move=1119ms); $count such frame(s) since this renderer started"

    private val said = listOf("something else", leftOut(1), leftOut(50), leftOut(100))

    private val ranDry =
        "audio underrun #3 at 13019ms: the output ran dry (buffer 1000ms, 3633ms since it was last fed)"

    /** [toneFrames] frames of each part's sound and then these of its pause, counted from the start of the part. */
    private fun film(pauses: List<List<Int>>, toneFrames: Int = 15): List<Int> =
        pauses.flatMapIndexed { part, pause -> ((0 until toneFrames) + pause).map { part * PART + it } }

    private fun picture(drawn: List<Int>, log: List<String> = said) =
        PictureWithTheSound(drawn, log, framesPerPart = PART, framesPerTone = TONE)

    @Test
    fun `a picture that jumps with the sound is right`() {
        val picture = picture(film(List(7) { listOf(15, 16) } + listOf(listOf(44))))

        assertEquals(listOf(2, 2, 2, 2, 2, 2, 2, 1), picture.inEachPause)
        assertEquals(99, picture.leftOut)
        assertNull(picture.fault)
    }

    @Test
    fun `a slow machine that draws fewer frames is right too`() {
        // The pauses of a red run in CI, where 83 of 100 frames came from the sound.
        val slow = listOf(listOf(15, 36), listOf(15, 16, 44)) + List(5) { listOf(15, 16, 36) } + listOf(listOf(15))
        val drawn = film(slow, toneFrames = 12)

        assertTrue(drawn.count { it % PART < TONE } < drawn.size * 0.85)
        assertNull(picture(drawn).fault)
    }

    @Test
    fun `a picture that plays the pauses is behind`() {
        val fault = picture(film(List(8) { (TONE until PART).toList() })).fault

        assertTrue("$fault", fault.orEmpty().startsWith("the picture played a pause"))
    }

    @Test
    fun `one pause that is played is enough`() {
        val pauses = List(7) { if (it == 4) (15..30).toList() else listOf(15, 16) }

        assertNotNull(picture(film(pauses + listOf(listOf(44)))).fault)
    }

    /** The pauses of a run on an emulator slowed on purpose, where the output ran dry five times. */
    private val choked = listOf(
        listOf(15, 16, 40, 41),
        listOf(16, 42),
        listOf(15, 16, 32),
        listOf(16),
        listOf(16, 32),
        listOf(16, 35, 36, 37, 39, 40, 41, 42, 43, 44),
        listOf(15, 16, 32),
        listOf(16, 17),
    )

    @Test
    fun `the end of a pause may be drawn when the player says that its output ran dry`() {
        assertNull(picture(film(choked), said + ranDry).fault)
        assertNotNull(picture(film(choked)).fault)
    }

    @Test
    fun `one bad moment late in the film is not a picture that falls behind`() {
        val pauses = List(7) { if (it == 5) (32..41).toList() else listOf(15) }

        assertNull(picture(film(pauses + listOf(listOf(44))), said + ranDry).fault)
    }

    @Test
    fun `a pause that is played is wrong although the output ran dry`() {
        val pauses = List(7) { if (it == 4) (15..30).toList() else listOf(15, 16) }

        val fault = picture(film(pauses + listOf(listOf(44))), said + ranDry).fault

        assertTrue("$fault", fault.orEmpty().startsWith("the picture played a pause"))
    }

    @Test
    fun `a player that leaves out no frame is wrong although the output ran dry`() {
        assertNotNull(picture(film(choked), listOf("something else", ranDry)).fault)
    }

    @Test
    fun `a picture that loses a little more at every pause is behind`() {
        val fault = picture(film(List(7) { (15..15 + it).toList() } + listOf(listOf(44)))).fault

        assertTrue("$fault", fault.orEmpty().startsWith("the picture falls further behind"))
    }

    @Test
    fun `a player that leaves out no frame of a pause is wrong however few are drawn`() {
        val drawn = film(List(7) { listOf(15, 22, 36) } + listOf(listOf(44)))

        assertNotNull(picture(drawn, log = listOf("something else")).fault)
        assertNotNull(picture(drawn, log = listOf(leftOut(1))).fault)
        assertNull(picture(drawn).fault)
    }

    @Test
    fun `frames left out of an earlier film do not count for this one`() {
        val drawn = film(List(7) { listOf(15, 16) } + listOf(listOf(44)))

        assertNotNull(picture(drawn, log = listOf(leftOut(150))).fault)
        assertNull(picture(drawn, log = listOf(leftOut(150), leftOut(200))).fault)
    }

    private companion object {
        const val PART = 45
        const val TONE = 15
    }
}
