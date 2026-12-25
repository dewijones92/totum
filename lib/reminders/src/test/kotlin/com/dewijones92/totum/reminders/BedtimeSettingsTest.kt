package com.dewijones92.totum.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class BedtimeSettingsTest {
    private val zone = ZoneId.of("Europe/London")
    private val on = BedtimeSettings(enabled = true)
    private val free = BedtimeContext(timerArmed = false, kidLocked = false, live = false, declined = null)
    private val friday = BedtimeNight(at(6, 22), at(7, 6))
    private val saturday = BedtimeNight(at(7, 22), at(8, 6))

    private fun at(day: Int, hour: Int, minute: Int = 0): Instant =
        LocalDateTime.of(2026, 11, day, hour, minute).atZone(zone).toInstant()

    @Test
    fun `a night runs through midnight to the morning`() {
        assertTrue(on.isBedtime(at(6, 23), zone))
        assertTrue(on.isBedtime(at(7, 3), zone))
        assertFalse(on.isBedtime(at(7, 7), zone))
        assertEquals(at(7, 6), on.runEnd(at(6, 23), zone))
        assertEquals(at(7, 6), on.runEnd(at(7, 3), zone))
        assertNull(on.runEnd(at(7, 7), zone))
        assertEquals(at(7, 22), on.nextStart(at(7, 7), zone))
    }

    @Test
    fun `only the chosen nights count`() {
        val fridayOnly = on.copy(nights = setOf(DayOfWeek.FRIDAY))
        assertTrue(fridayOnly.isBedtime(at(7, 3), zone))
        assertFalse(fridayOnly.isBedtime(at(7, 23), zone))
        assertFalse(fridayOnly.isBedtime(at(8, 3), zone))
        assertFalse(on.copy(nights = emptySet()).isBedtime(at(6, 23), zone))
    }

    @Test
    fun `a start before the end is one window in the day, and equal times are none`() {
        val afternoon = on.copy(startMinuteOfDay = 60, wakeMinuteOfDay = 360)
        assertTrue(afternoon.isBedtime(at(7, 3), zone))
        assertFalse(afternoon.isBedtime(at(6, 23), zone))
        val never = on.copy(startMinuteOfDay = 360, wakeMinuteOfDay = 360)
        assertFalse(never.isBedtime(at(7, 3), zone))
        assertNull(never.nextStart(at(7, 3), zone))
        assertEquals(BedtimeStatus.NoHours, never.status(at(7, 3), zone, free))
    }

    @Test
    fun `it arms unless something says not to, and says why`() {
        val night = at(6, 23)
        assertEquals(BedtimeDecision.Arm(friday), on.decide(night, zone, free))
        val skipped = listOf(
            on.copy(enabled = false).decide(night, zone, free),
            on.decide(at(6, 12), zone, free),
            on.decide(night, zone, free.copy(timerArmed = true)),
            on.decide(night, zone, free.copy(kidLocked = true)),
            on.decide(night, zone, free.copy(live = true)),
            on.decide(night, zone, free.copy(declined = friday)),
        )
        assertTrue(skipped.all { it is BedtimeDecision.Skip })
        assertTrue((skipped[1] as BedtimeDecision.Skip).why.contains("22:00 to 06:00"))
        assertEquals(BedtimeDecision.Arm(saturday), on.decide(at(7, 23), zone, free.copy(declined = friday)))
    }

    @Test
    fun `the status says what is next`() {
        assertEquals(BedtimeStatus.Off, on.copy(enabled = false).status(at(6, 23), zone, free))
        assertEquals(BedtimeStatus.Upcoming(at(6, 22)), on.status(at(6, 12), zone, free))
        assertEquals(BedtimeStatus.Tonight(at(7, 6), armed = false, declined = false), on.status(at(6, 23), zone, free))
        val armedAndDeclined = free.copy(timerArmed = true, declined = friday)
        assertEquals(
            BedtimeStatus.Tonight(at(7, 6), armed = true, declined = true),
            on.status(at(6, 23), zone, armedAndDeclined)
        )
    }

    @Test
    fun `settings are clamped and survive a round trip`() {
        val wild = BedtimeSettings(startMinuteOfDay = 5000, wakeMinuteOfDay = -4, fadeSeconds = 900).validated()
        assertEquals(DayHours.MINUTES_PER_DAY - 1, wild.startMinuteOfDay)
        assertEquals(0, wild.wakeMinuteOfDay)
        assertEquals(BedtimeSettings.MAX_FADE_SECONDS, wild.fadeSeconds)
        val custom = on.copy(nights = setOf(DayOfWeek.MONDAY), fadeSeconds = 35)
        assertEquals(custom, BedtimeCodec.decode(BedtimeCodec.encode(custom)))
    }

    @Test
    fun `the codec ignores keys it does not know and clamps what it reads`() {
        val read = BedtimeCodec.decode(
            """{"enabled":true,"startMinuteOfDay":9999,"fadeSeconds":-5,"somethingNew":"x"}""",
        )

        assertTrue(read.enabled)
        assertEquals(DayHours.MINUTES_PER_DAY - 1, read.startMinuteOfDay)
        assertEquals(0, read.fadeSeconds)
        assertEquals(DayOfWeek.entries.toSet(), read.nights)
    }

    @Test
    fun `a night ends at its own morning whether or not the next night is chosen`() {
        val weekend = on.copy(nights = setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY))

        assertEquals(at(7, 6), weekend.runEnd(at(6, 23), zone))
        assertEquals(at(7, 6), weekend.copy(nights = setOf(DayOfWeek.FRIDAY)).runEnd(at(6, 23), zone))
        assertEquals(at(8, 6), weekend.runEnd(at(7, 23), zone))
    }

    @Test
    fun `the next start skips a night that is not chosen`() {
        val fridayOnly = on.copy(nights = setOf(DayOfWeek.FRIDAY))

        assertEquals(at(13, 22), fridayOnly.nextStart(at(7, 23), zone))
    }

    @Test
    fun `a decision made inside a night that was declined arms again the night after`() {
        val declinedTonight = free.copy(declined = friday)

        assertTrue(on.decide(at(6, 23), zone, declinedTonight) is BedtimeDecision.Skip)
        assertEquals(BedtimeDecision.Arm(saturday), on.decide(at(7, 22, 30), zone, declinedTonight))
    }

    @Test
    fun `a declined night stays declined whatever its hours or the nights become, and the next one never is`() {
        val afterMidnight = on.copy(startMinuteOfDay = 60)
        val changed = mapOf(
            "as it was" to on,
            "ends later" to on.copy(wakeMinuteOfDay = 8 * 60),
            "ends earlier" to on.copy(wakeMinuteOfDay = 5 * 60),
            "starts earlier" to on.copy(startMinuteOfDay = 20 * 60),
            "starts after midnight" to afterMidnight,
            "only weekends" to on.copy(nights = setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)),
            "every other night" to on.copy(nights = on.nights - DayOfWeek.SUNDAY),
        )
        changed.forEach { (how, after) ->
            val declined = free.copy(declined = friday)
            assertTrue("$how, the same night", after.decide(at(7, 2), zone, declined) is BedtimeDecision.Skip)
            val tonight = after.status(at(7, 2), zone, declined) as BedtimeStatus.Tonight
            assertTrue("$how, and the page says so", tonight.declined)
            assertTrue("$how, the next night", after.decide(at(8, 2), zone, declined) is BedtimeDecision.Arm)
        }
        assertTrue("later than it used to end", changed.getValue("ends later").isDeclinedAt(at(7, 7)))
    }

    @Test
    fun `a night declined after midnight is the evening before's, also once it starts before midnight`() {
        val afterMidnight = on.copy(startMinuteOfDay = 60)
        val declined = checkNotNull(afterMidnight.nightAt(at(7, 2), zone))
        assertEquals(BedtimeNight(at(7, 1), at(7, 6)), declined)

        val context = free.copy(declined = declined)
        assertTrue(on.decide(at(7, 3), zone, context) is BedtimeDecision.Skip)
        val evening = on.decide(at(7, 22), zone, context)
        assertEquals("Saturday evening is another night", BedtimeDecision.Arm(saturday), evening)
    }

    @Test
    fun `a night is stored whole, and one stored as its end alone is still that night`() {
        assertEquals(friday, BedtimeNight.decode(friday.encode()))

        val old = BedtimeNight.decode(at(7, 6).toString())
        assertTrue(old.isTheSameNightAs(friday))
        assertFalse(old.isTheSameNightAs(saturday))
    }

    @Test
    fun `switched on with nothing to start it says which is missing`() {
        assertEquals(BedtimeStatus.NoNights, on.copy(nights = emptySet()).status(at(6, 23), zone, free))
        val sameTime = on.copy(startMinuteOfDay = 360, wakeMinuteOfDay = 360)
        assertEquals(BedtimeStatus.NoHours, sameTime.status(at(6, 23), zone, free))
        assertEquals(BedtimeStatus.Off, sameTime.copy(enabled = false).status(at(6, 23), zone, free))
    }

    private fun BedtimeSettings.isDeclinedAt(now: Instant) =
        decide(now, zone, free.copy(declined = friday)) is BedtimeDecision.Skip
}
