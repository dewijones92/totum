package com.dewijones92.totum.support

import org.junit.Assert.assertEquals
import org.junit.Test

class SilenceTakenOutTest {

    private fun stretch(cut: Int, removedMs: Long, ofMs: Long) =
        "this stretch: cut $cut pause(s), removed ${removedMs}ms from ${ofMs}ms of audio (cut level 32, noise floor 90)"

    @Test
    fun `one stretch is the whole recording`() {
        assertEquals(15_664, SilenceTakenOut(listOf("something else", stretch(8, 15_664, 24_007)), 24_000).totalMs)
    }

    @Test
    fun `a change of speed ends a stretch and both count`() {
        val log = listOf(stretch(2, 2_220, 4_300), "user speed -> 2.0", stretch(7, 13_420, 19_700))

        assertEquals(15_640, SilenceTakenOut(log, 24_000).totalMs)
    }

    @Test
    fun `what was cut before a seek does not make up for a pause that was left in after it`() {
        val log = listOf(stretch(1, 1_960, 3_200), stretch(6, 11_760, 21_000))

        assertEquals(11_760, SilenceTakenOut(log, 21_000).totalMs)
    }

    @Test
    fun `an earlier item does not count`() {
        val log = listOf(stretch(8, 15_680, 24_000), stretch(1, 1_960, 24_000))

        assertEquals(1_960, SilenceTakenOut(log, 24_000).totalMs)
    }

    @Test
    fun `a player that cut nothing says nothing`() {
        assertEquals(0, SilenceTakenOut(listOf("cutting pauses over 150ms to 40ms"), 24_000).totalMs)
    }
}
