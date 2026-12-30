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
        assertTrue(pace.keepsUp)
    }

    @Test
    fun `on a phone that cannot keep up it stops falling, once and for the visit`() {
        pace.now(Showing.FIRST_SCREEN, falling = true)
        pictures(Pace.STRETCH - 1, ms = 80)
        assertTrue("it gave up on too few pictures", pace.keepsUp)
        pictures(count = 1, ms = 80)
        assertFalse(pace.keepsUp)
        pictures(count = 500, ms = 5)
        assertFalse("it began again", pace.keepsUp)
        assertEquals("90 of 90 pictures were late at the first_screen", Vitals.snapshot()["kids.pictures.simpler"])
    }

    @Test
    fun `a ride that is drawn too slowly gets the simpler picture, and the report says so`() {
        pace.now(Showing.RIDE, falling = false)
        pictures(count = 54, ms = 12)
        pictures(count = 36, ms = 50)
        assertFalse(pace.keepsUp)
        val told = Vitals.snapshot()
        assertEquals("36 of 90 pictures were late at the ride", told["kids.pictures.simpler"])
        assertEquals("40% late, the longest 50ms", told["kids.pictures.ride"])
        pace.now(Showing.RIDE, falling = false)
        pictures(count = 500, ms = 5)
        assertFalse("the next ride moves the hills again", pace.keepsUp)
    }

    @Test
    fun `a ride that is drawn in time keeps the full picture`() {
        pace.now(Showing.RIDE, falling = false)
        repeat(20) {
            pictures(count = 80, ms = 12)
            pictures(count = 10, ms = 60)
        }
        assertTrue(pace.keepsUp)
        assertEquals(null, Vitals.snapshot()["kids.pictures.simpler"])
    }

    @Test
    fun `without rain or snow there is nothing to leave out`() {
        pace.now(Showing.GAME, falling = false)
        pictures(count = 500, ms = 80)
        assertTrue(pace.keepsUp)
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
