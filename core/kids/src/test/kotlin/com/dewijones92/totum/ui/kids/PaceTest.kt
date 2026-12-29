package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.common.Vitals
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PaceTest {
    private val pace = Pace()

    @Before
    @After
    fun forget() = Vitals.clear()

    private fun pictures(count: Int, ms: Long) = repeat(count) { pace.took(ms) }

    @Test
    fun `on a phone that keeps up it goes on falling`() {
        pace.now(Showing.JOURNEY, falling = true)
        repeat(20) {
            pictures(count = 80, ms = 12)
            pictures(count = 10, ms = 60)
        }
        assertTrue(pace.falls)
    }

    @Test
    fun `on a phone that cannot keep up it stops falling, once and for the visit`() {
        pace.now(Showing.FIRST_SCREEN, falling = true)
        pictures(Pace.STRETCH - 1, ms = 80)
        assertTrue("it gave up on too few pictures", pace.falls)
        pictures(count = 1, ms = 80)
        assertFalse(pace.falls)
        pictures(count = 500, ms = 5)
        assertFalse("it began again", pace.falls)
        assertEquals("90 of 90 pictures were late", Vitals.snapshot()["kids.pictures.stopped_falling"])
    }

    @Test
    fun `without rain or snow there is nothing to leave out`() {
        pace.now(Showing.GAME, falling = false)
        pictures(count = 500, ms = 80)
        assertTrue(pace.falls)
    }

    @Test
    fun `the report says how smooth each part was, and not how long a child played`() {
        pace.now(Showing.GAME, falling = false)
        pictures(count = 27, ms = 10)
        pictures(count = 3, ms = 51)
        pace.now(Showing.JOURNEY, falling = false)
        pictures(count = 30, ms = 9)
        val told = mapOf(
            "kids.pictures.game" to "10% late, the longest 51ms",
            "kids.pictures.journey" to "0% late, the longest 9ms",
        )
        assertEquals(told, Vitals.snapshot())
        pace.now(Showing.GAME, falling = false)
        repeat(100) {
            pictures(count = 27, ms = 10)
            pictures(count = 3, ms = 51)
        }
        assertEquals("a long visit reads like a short one", told, Vitals.snapshot())
    }
}
