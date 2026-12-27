package com.dewijones92.totum.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResetSeekGuardTest {

    @Test
    fun `consumes a landing seek to zero for the armed item once`() {
        val guard = ResetSeekGuard()
        guard.arm("item-1")

        assertTrue(guard.consume("item-1", 0L))
        assertFalse(guard.consume("item-1", 0L))
    }

    @Test
    fun `consumes a landing seek within tolerance for cast or remote rounding`() {
        val guard = ResetSeekGuard()
        guard.arm("item-1")

        assertTrue(guard.consume("item-1", 800L))
    }

    @Test
    fun `does not suppress a seek for a different item`() {
        val guard = ResetSeekGuard()
        guard.arm("item-1")

        assertFalse(guard.consume("item-2", 0L))
        assertFalse(guard.consume("item-1", 0L))
    }

    @Test
    fun `does not suppress a seek far past the start`() {
        val guard = ResetSeekGuard()
        guard.arm("item-1")

        assertFalse(guard.consume("item-1", 5_000L))
        assertFalse(guard.consume("item-1", 0L))
    }

    @Test
    fun `clear disarms a pending reset so a manual seek to zero still saves`() {
        val guard = ResetSeekGuard()
        guard.arm("item-1")
        guard.clear()

        assertFalse(guard.consume("item-1", 0L))
    }
}
