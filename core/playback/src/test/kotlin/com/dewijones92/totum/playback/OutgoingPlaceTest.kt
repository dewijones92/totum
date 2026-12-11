package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutgoingPlaceTest {

    @Test
    fun `an item being switched away from mid-way has its place saved`() {
        val verdict = OutgoingPlace.verdict("a", "b", ended = false, positionMs = 42_000)

        assertEquals(OutgoingPlace.Verdict.Save(Chosen.NO), verdict)
    }

    @Test
    fun `an item that ended is not saved at its end, its played mark is the record`() {
        val verdict = OutgoingPlace.verdict("a", "b", ended = true, positionMs = 600_000)

        assertTrue(verdict.toString(), verdict is OutgoingPlace.Verdict.Keep)
    }

    @Test
    fun `the same item starting again is not a switch, so nothing is saved`() {
        val verdict = OutgoingPlace.verdict("a", "a", ended = false, positionMs = 42_000)

        assertTrue(verdict.toString(), verdict is OutgoingPlace.Verdict.Keep)
    }

    @Test
    fun `nothing is saved when the player held no item or no place`() {
        assertTrue(OutgoingPlace.verdict(null, "b", ended = false, positionMs = 42_000) is OutgoingPlace.Verdict.Keep)
        assertTrue(OutgoingPlace.verdict("", "b", ended = false, positionMs = 42_000) is OutgoingPlace.Verdict.Keep)
        assertTrue(OutgoingPlace.verdict("a", "b", ended = false, positionMs = 0) is OutgoingPlace.Verdict.Keep)
    }
}
