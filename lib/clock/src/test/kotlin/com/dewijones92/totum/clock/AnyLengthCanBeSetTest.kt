package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Test

class AnyLengthCanBeSetTest {
    private val day = TimeParts(24, 0, 0)

    @Test
    fun `a whole day can be typed and stepped to, and nothing goes over it`() {
        assertEquals(TimerLengths.LONGEST_MS, TimeParts(0, 0, 0).with(TimePart.HOURS, 24).totalMs)
        assertEquals(day, TimeParts(23, 0, 0).stepped(TimePart.HOURS, 1))
        assertEquals(day, TimeParts(0, 0, 0).stepped(TimePart.HOURS, -1))
        assertEquals(day, TimeParts(0, 30, 0).with(TimePart.HOURS, 24))
        assertEquals(day, day.stepped(TimePart.MINUTES, 1))
        assertEquals(day, TimeParts.of(TimerLengths.LONGEST_MS))
    }

    @Test
    fun `the hours go round without taking the minutes along`() {
        assertEquals(TimeParts(0, 30, 5), TimeParts(23, 30, 5).stepped(TimePart.HOURS, 1))
        assertEquals(TimeParts(23, 30, 5), TimeParts(0, 30, 5).stepped(TimePart.HOURS, -1))
        assertEquals(TimeParts(0, 0, 0), day.stepped(TimePart.HOURS, 1))
        assertEquals(TimeParts(1, 0, 0), TimeParts(1, 59, 0).stepped(TimePart.MINUTES, 1))
        assertEquals(TimeParts(1, 59, 0), TimeParts(1, 0, 0).with(TimePart.MINUTES, 75))
    }
}
