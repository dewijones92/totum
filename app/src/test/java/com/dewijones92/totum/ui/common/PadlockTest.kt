package com.dewijones92.totum.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PadlockTest {
    private val kept = mutableListOf<Boolean>()

    @Test
    fun `a padlock is as it was kept, and keeps each change once`() {
        val padlock = Padlock("test", kept = true) { kept += it }
        assertTrue(padlock.locked.value)
        padlock.set(true, "again")
        assertEquals(emptyList<Boolean>(), kept)
        padlock.toggle("a hold")
        assertFalse(padlock.locked.value)
        padlock.toggle("the button")
        assertEquals(listOf(false, true), kept)
    }
}
