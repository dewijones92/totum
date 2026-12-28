package com.dewijones92.totum.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResetSeekGuardTest {

    private var elapsed = 1_000L
    private val guard = ResetSeekGuard { elapsed }

    @Test
    fun `every landing of the reset is left out, however many there are`() {
        guard.arm("item-1")

        assertTrue(guard.leavesOut("item-1", 0L, sought = true))
        assertTrue(guard.leavesOut("item-1", 800L, sought = true))
        assertTrue(guard.leavesOut("item-1", 0L, sought = false))
    }

    @Test
    fun `the old place reported before the seek has landed is left out`() {
        guard.arm("item-1")
        elapsed += 500

        assertTrue(guard.leavesOut("item-1", 1_500_000L, sought = false))
    }

    @Test
    fun `a place played to after the reset is saved, at any speed the player offers`() {
        guard.arm("item-1")
        elapsed += 6_000

        assertFalse(guard.leavesOut("item-1", 18_000L, sought = false))
    }

    @Test
    fun `a place the listener seeks to after the reset is saved at once`() {
        guard.arm("item-1")
        elapsed += 500

        assertFalse(guard.leavesOut("item-1", 900_000L, sought = true))
        assertFalse(guard.leavesOut("item-1", 900_500L, sought = false))
    }

    @Test
    fun `a paused item stays unplayed however long it sits at the start`() {
        guard.arm("item-1")
        elapsed += 3_600_000

        assertTrue(guard.leavesOut("item-1", 0L, sought = false))
    }

    @Test
    fun `another item, and an item whose reset was cleared, are saved as ever`() {
        guard.arm("item-1")
        assertFalse(guard.leavesOut("item-2", 0L, sought = true))

        guard.clear()
        assertFalse(guard.leavesOut("item-1", 0L, sought = true))
    }
}
