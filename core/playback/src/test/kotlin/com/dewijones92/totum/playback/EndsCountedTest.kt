package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EndsCountedTest {

    private var clock = 10_000L
    private val ends = EndsCounted { clock }

    @Test
    fun `one end heard from the player and from the TV is one end, so the queue moves one item`() {
        assertNull(ends.alreadyCounted("a", "the player reached its end"))
        clock += 400

        val why = ends.alreadyCounted("a", "the receiver dropped it")

        assertTrue("$why", why != null && "400ms" in why && "the player reached its end" in why)
    }

    @Test
    fun `the next item ending straight after is its own end`() {
        assertNull(ends.alreadyCounted("a", "ended"))
        assertNull(ends.alreadyCounted("b", "ended"))
    }

    @Test
    fun `an item on repeat ends every time it is played, and a duplicate never extends the window`() {
        assertNull(ends.alreadyCounted("a", "ended"))
        val counted = List(4) {
            clock += 1_000
            ends.alreadyCounted("a", "ended") == null
        }

        assertEquals(listOf(false, false, true, false), counted)
    }
}
