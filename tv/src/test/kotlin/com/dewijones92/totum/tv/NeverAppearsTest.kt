package com.dewijones92.totum.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NeverAppearsTest {
    private val rule = NeverAppears()
    private var atMs = 50_000L

    private fun seconds(count: Int, shown: Int = 0, couldShow: Boolean = true): List<Boolean> = (1..count).map {
        atMs += 1_000
        rule.isSo(atMs, shown, couldShow)
    }

    @Test
    fun `a decoder that has shown nothing for eight seconds, though it could, has stopped`() {
        assertFalse(seconds(8).any { it })
        assertTrue(seconds(1).single())
    }

    @Test
    fun `one frame is enough, however long it stands`() {
        assertFalse(seconds(5).any { it })
        assertFalse(seconds(60, shown = 1).any { it })
    }

    @Test
    fun `a pause, a slow network or no screen is not held against it, and it gets its whole time after that`() {
        seconds(7)
        assertFalse(seconds(60, couldShow = false).any { it })

        assertFalse(seconds(8).any { it })
        assertTrue(seconds(1).single())
    }

    @Test
    fun `the next decoder gets its whole time too`() {
        seconds(9)

        rule.startAgain()

        assertFalse(seconds(8).any { it })
    }
}
