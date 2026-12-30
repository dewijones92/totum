package com.dewijones92.totum.playback.cast.control

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreshAddressOnceTest {

    private var nowMs = 1_000L
    private val fresh = FreshAddressOnce { nowMs }

    @Test
    fun `a new address is asked for once, and again when that one had time to run out too`() {
        assertTrue(fresh.isDue("film"))
        assertFalse(fresh.isDue("film"))

        nowMs += FreshAddressOnce.AGAIN_AFTER_MS

        assertTrue(fresh.isDue("film"))
    }

    @Test
    fun `each item has its own turn`() {
        assertTrue(fresh.isDue("film"))
        assertTrue(fresh.isDue("song"))
        assertFalse(fresh.isDue("song"))
    }
}
