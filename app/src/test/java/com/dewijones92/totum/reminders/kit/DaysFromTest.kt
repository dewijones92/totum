package com.dewijones92.totum.reminders.kit

import androidx.compose.material3.ExperimentalMaterial3Api
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
class DaysFromTest {
    private val today = LocalDate.of(2027, 1, 1)
    private val days = DaysFrom(today)

    @Test
    fun `today and later can be picked, yesterday cannot`() {
        assertFalse(days.isSelectableDate(millisOf(today.minusDays(1))))
        assertTrue(days.isSelectableDate(millisOf(today)))
        assertTrue(days.isSelectableDate(millisOf(today.plusYears(1))))
    }

    @Test
    fun `last year cannot be picked`() {
        assertFalse(days.isSelectableYear(2026))
        assertTrue(days.isSelectableYear(2027))
        assertTrue(days.isSelectableYear(2028))
    }

    @Test
    fun `a day goes to the calendar and back as the same day`() {
        val leapDay = LocalDate.of(2028, 2, 29)
        assertEquals(leapDay, dayAt(millisOf(leapDay)))
    }
}
