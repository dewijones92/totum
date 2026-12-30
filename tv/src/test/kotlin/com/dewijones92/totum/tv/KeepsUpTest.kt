package com.dewijones92.totum.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepsUpTest {
    private val keepsUp = KeepsUp()
    private var atMs = 50_000L
    private var shown = 0
    private var dropped = 0

    private fun seconds(count: Int, shows: Int, drops: Int, moves: Boolean = true): List<Boolean> = (1..count).map {
        atMs += 1_000
        shown += shows
        dropped += drops
        keepsUp.tooSlow(atMs, shown, dropped, moves)
    }

    @Test
    fun `a TV that shows its frames keeps up, for as long as it plays`() {
        assertFalse(seconds(60, shows = 24, drops = 0).any { it })
        assertEquals(KeepsUp.Frames(missed = 0, all = 144), keepsUp.last)
    }

    @Test
    fun `a TV that misses half of them is too slow, and it is known within ten seconds`() {
        assertTrue(seconds(10, shows = 12, drops = 12).last())
        assertEquals(KeepsUp.Frames(missed = 72, all = 144), keepsUp.last)
    }

    @Test
    fun `a hiccup at the start is not held against it`() {
        assertFalse(seconds(3, shows = 0, drops = 24).any { it })
        assertFalse(seconds(30, shows = 24, drops = 0).any { it })
    }

    @Test
    fun `nor is a second of trouble in the middle`() {
        seconds(20, shows = 24, drops = 0)

        assertFalse(seconds(1, shows = 0, drops = 24).any { it })
        assertFalse(seconds(20, shows = 24, drops = 0).any { it })
    }

    @Test
    fun `a TV that falls behind later is too slow then`() {
        assertFalse(seconds(30, shows = 24, drops = 0).any { it })

        assertTrue(seconds(6, shows = 10, drops = 14).last())
    }

    @Test
    fun `what is paused or waits for the network says nothing, and it starts to count again after it`() {
        seconds(8, shows = 12, drops = 12)

        assertFalse(seconds(5, shows = 0, drops = 0, moves = false).any { it })
        assertNull(keepsUp.last)
        assertFalse(seconds(9, shows = 12, drops = 12).any { it })
        assertTrue(seconds(1, shows = 12, drops = 12).last())
    }

    @Test
    fun `counts that start again at nothing are another decoder's`() {
        seconds(9, shows = 24, drops = 0)
        shown = 0
        dropped = 0

        assertFalse(seconds(8, shows = 12, drops = 12).any { it })
    }

    @Test
    fun `a picture that hardly changes has too few frames to judge by`() {
        assertFalse(seconds(30, shows = 1, drops = 1).any { it })
    }
}
