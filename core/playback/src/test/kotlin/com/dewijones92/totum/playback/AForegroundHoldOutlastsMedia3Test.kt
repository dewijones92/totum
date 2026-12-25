package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AForegroundHoldOutlastsMedia3Test {

    private var clock = 0L
    private val hold = ForegroundHold(windowMs = TWO_HOURS, now = { clock })

    @Test
    fun `a pause longer than media3's ten minutes keeps the service in the foreground`() {
        hold.playing(true)
        clock += MINUTE
        hold.playing(false)
        clock += 30 * MINUTE

        assertTrue(hold.startInForeground(mediaWants = false, hasItem = true, stopped = false))
    }

    @Test
    fun `it lets go two hours after playback stopped`() {
        hold.playing(false)
        clock += TWO_HOURS

        assertFalse(hold.startInForeground(mediaWants = false, hasItem = true, stopped = false))
        assertEquals(0L, hold.msUntilRelease())
    }

    @Test
    fun `a stopped player or an empty one is not held`() {
        hold.playing(false)

        assertFalse(hold.startInForeground(mediaWants = false, hasItem = true, stopped = true))
        assertFalse(hold.startInForeground(mediaWants = false, hasItem = false, stopped = false))
    }

    @Test
    fun `nothing that never played is held`() {
        assertFalse(hold.startInForeground(mediaWants = false, hasItem = true, stopped = false))
    }

    @Test
    fun `whatever media3 asks for itself is always granted`() {
        assertTrue(hold.startInForeground(mediaWants = true, hasItem = false, stopped = true))
    }

    @Test
    fun `it says it keeps the service in the foreground only when android says it is there, and once`() {
        pausedPastMedia3sLimit()

        val kept = hold.report(inForeground = true)

        assertEquals(false, kept?.wrong)
        assertTrue("$kept", "keeping the service in the foreground while paused for another 90m" in "${kept?.line}")
        assertNull(hold.report(inForeground = true))
    }

    @Test
    fun `a hold android does not show is told as wrong, not as kept`() {
        pausedPastMedia3sLimit()

        val refused = hold.report(inForeground = false)

        assertEquals(true, refused?.wrong)
        assertTrue("$refused", "NOT in the foreground though it was asked to be" in "${refused?.line}")
    }

    @Test
    fun `with nothing to play, media3 takes the card away and leaves, and nobody refused anything`() {
        hold.startInForeground(mediaWants = true, hasItem = false, stopped = true)
        assertNull(hold.report(inForeground = false))

        hold.startInForeground(mediaWants = true, hasItem = true, stopped = true)
        assertNull(hold.report(inForeground = false))
    }

    @Test
    fun `a playing item android does not show in the foreground is told as wrong`() {
        hold.playing(true)
        hold.startInForeground(mediaWants = true, hasItem = true, stopped = false)

        assertEquals(true, hold.report(inForeground = false)?.wrong)
    }

    @Test
    fun `leaving after the two hours is told with what android shows`() {
        pausedPastMedia3sLimit()
        hold.report(inForeground = true)
        clock += TWO_HOURS
        hold.startInForeground(mediaWants = false, hasItem = true, stopped = false)

        val left = hold.report(inForeground = false)

        assertEquals(false, left?.wrong)
        assertTrue("$left", "letting the service leave the foreground" in "${left?.line}")
        assertTrue("$left", "in the foreground=false" in "${left?.line}")
    }

    @Test
    fun `ordinary playing says nothing`() {
        hold.playing(true)
        hold.startInForeground(mediaWants = true, hasItem = true, stopped = false)

        assertNull(hold.report(inForeground = true))
    }

    private fun pausedPastMedia3sLimit() {
        hold.playing(false)
        clock += 30 * MINUTE
        assertTrue(hold.startInForeground(mediaWants = false, hasItem = true, stopped = false))
    }

    private companion object {
        const val MINUTE = 60_000L
        const val TWO_HOURS = 120 * MINUTE
    }
}
