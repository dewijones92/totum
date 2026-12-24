package com.dewijones92.totum.dailyalarms

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ATimeThatHasGoneTest {
    private val now = LocalDateTime.of(2026, 12, 24, 18, 47)

    private fun once(at: LocalDateTime?) =
        NewAlarmChoice("Bins", AlarmKind.ALARM, Repeat.ONCE, emptySet(), at, at?.toLocalTime())

    @Test
    fun `earlier today and this very minute have gone, the next minute has not`() {
        assertTrue(once(now.minusHours(2)).hasGone(now))
        assertTrue(once(now).hasGone(now))
        assertFalse(once(now.plusMinutes(1)).hasGone(now))
    }

    @Test
    fun `nothing chosen has not gone, and neither has an alarm that repeats`() {
        assertFalse(once(null).hasGone(now))
        val daily = once(now.minusHours(2)).copy(repeat = Repeat.EVERY_DAY, days = DailyAlarm.EVERY_DAY)
        assertFalse(daily.hasGone(now))
    }
}
