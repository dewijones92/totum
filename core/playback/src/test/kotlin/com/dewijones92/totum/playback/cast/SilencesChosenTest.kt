package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SilencesChosenTest {

    private val silences = SilencesChosen()

    @Test
    fun `what was switched for one item says nothing about another`() {
        assertNull(silences.of("talk"))
        silences.choose("talk", skips = true)
        assertEquals(true, silences.of("talk"))
        assertNull("a song has its own choice", silences.of("song"))

        silences.choose("song", skips = false)
        assertEquals(false, silences.of("song"))
        assertNull("the talk is made anew with its choice", silences.of("talk"))
    }

    @Test
    fun `only a change is news`() {
        assertTrue(silences.choose("talk", skips = true))
        assertFalse(silences.choose("talk", skips = true))
        assertTrue(silences.choose("talk", skips = false))
        assertTrue(silences.choose("song", skips = false))
    }
}
