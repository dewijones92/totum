package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BigViewRulesTest {
    private val choices = ClockChoices()

    private fun signs(minutes: Int, choices: ClockChoices = this.choices): Map<Int, Sign> =
        (minutes * 60 downTo 1).mapNotNull { left ->
            signBetween(minutes * MINUTE, left * 1_000L, (left - 1) * 1_000L, choices)?.let { left - 1 to it }
        }.toMap()

    @Test
    fun `half-way and five minutes left are each told once`() {
        assertEquals(mapOf(600 to Sign.HalfWay, 300 to Sign.MinutesLeft(5)), signs(20))
    }

    @Test
    fun `when both fall together only one is told, and a short timer is left in peace`() {
        assertEquals(mapOf(300 to Sign.MinutesLeft(5)), signs(10))
        assertEquals(mapOf(150 to Sign.HalfWay), signs(5))
        assertEquals(emptyMap<Int, Sign>(), signs(1))
    }

    @Test
    fun `when they come can be chosen`() {
        val none = ClockChoices(signHalfWay = false, signMinutesLeft = 0)
        assertEquals(mapOf(120 to Sign.MinutesLeft(2)), signs(20, none.copy(signMinutesLeft = 2)))
        assertEquals(emptyMap<Int, Sign>(), signs(20, none))
    }

    @Test
    fun `no sign as it ends`() {
        assertNull(signBetween(20 * MINUTE, 11 * MINUTE, 0, choices))
    }

    @Test
    fun `the colour goes with what is left`() {
        assertEquals(DiscPhase.PLENTY, discPhase(1f))
        assertEquals(DiscPhase.UNDER_HALF, discPhase(0.5f))
        assertEquals(DiscPhase.NEARLY_OVER, discPhase(0.25f))
    }

    @Test
    fun `the disc moves no oftener than can be seen, and once a second without animations`() {
        assertEquals(1_000L, discStepMs(20 * MINUTE, animations = true))
        assertEquals(83L, discStepMs(MINUTE, animations = true))
        assertEquals(50L, discStepMs(1_000, animations = true))
        assertEquals(1_000L, discStepMs(MINUTE, animations = false))
    }

    @Test
    fun `the screen stays on as chosen, always when locked, and not for ever after the end`() {
        assertTrue(screenAsk(chosen = true, locked = false, settledForMs = null).on)
        assertFalse(screenAsk(chosen = false, locked = false, settledForMs = null).on)
        assertTrue(screenAsk(chosen = false, locked = true, settledForMs = MINUTE).on)
        assertFalse(screenAsk(chosen = true, locked = true, settledForMs = LETS_GO_AFTER_MS).on)
    }

    @Test
    fun `the picture moves a little every minute and comes back`() {
        val nine = (0L until 9L).map { driftAt(it * MINUTE) }
        assertEquals(9, nine.toSet().size)
        assertEquals(nine.first(), driftAt(9 * MINUTE))
        assertEquals(0, nine.sumOf { it.x } + nine.sumOf { it.y })
    }

    @Test
    fun `the digits`() {
        assertEquals("20:00", countdownDigits(20 * MINUTE))
        assertEquals("20:00", countdownDigits(20 * MINUTE - 1))
        assertEquals("0:01", countdownDigits(1))
        assertEquals("1:05:09", countdownDigits(65 * MINUTE + 9_000))
    }

    @Test
    fun `hours, minutes and seconds go round, and are cut to size when typed`() {
        val parts = TimeParts.of(65 * MINUTE + 9_000)
        assertEquals(TimeParts(1, 5, 9), parts)
        assertEquals(65 * MINUTE + 9_000, parts.totalMs)
        assertEquals(59, TimeParts(0, 0, 0).stepped(TimePart.MINUTES, -1).minutes)
        assertEquals(0, TimeParts(0, 59, 0).stepped(TimePart.MINUTES, 1).minutes)
        assertEquals(4, TimeParts(0, 59, 0).stepped(TimePart.MINUTES, 5).minutes)
        assertEquals(23, parts.with(TimePart.HOURS, 99).hours)
        assertFalse(TimeParts(0, 0, 0).allowed)
    }
}
