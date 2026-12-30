package com.dewijones92.totum.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EngineAgeTest {
    private val version = "162.0.20261218144139"

    @Test
    fun `the age is read from the day it was built`() {
        assertEquals(11L, EngineAge.daysOld(version, LocalDate.of(2026, 12, 29)))
        assertEquals(0L, EngineAge.daysOld(version, LocalDate.of(2026, 12, 1)))
        assertNull(EngineAge.daysOld("162.0", LocalDate.of(2026, 12, 29)))
    }

    @Test
    fun `after thirty days it says so`() {
        assertFalse(EngineAge.isOld(version, LocalDate.of(2027, 1, 17)))
        assertTrue(EngineAge.isOld(version, LocalDate.of(2027, 1, 18)))
        assertFalse(EngineAge.isOld("made by hand", LocalDate.of(2027, 1, 18)))
    }
}
