package com.dewijones92.totum.exsurge

import com.dewijones92.totum.exsurge.ExsurgeEffect.Record
import com.dewijones92.totum.exsurge.ExsurgeState.Sitting
import com.dewijones92.totum.exsurge.ExsurgeState.Summoned
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class PlainTimerTest {

    private val zone = ZoneId.of("Europe/London")
    private val mondayTen = ZonedDateTime.of(2026, 10, 5, 10, 0, 0, 0, zone).toInstant()
    private val plain = ExsurgeSettings(enabled = true, sittingMinutes = 15)
    private val aware = plain.copy(stepAwareClock = true)
    private val plainContext = ExsurgeContext(plain, zone, stepsAvailable = true)
    private val awareContext = ExsurgeContext(aware, zone, stepsAvailable = true)

    private fun apply(memory: ExsurgeMemory, event: ExsurgeEvent, at: Instant, ctx: ExsurgeContext = plainContext) =
        ExsurgeMachine.apply(memory, event, at, ctx)

    private fun sitting(since: Instant = mondayTen, walkedAt: Instant? = null) =
        ExsurgeMemory(Sitting(since, walkedAt = walkedAt), nextSummonsId = 7)

    private fun Instant.plusMinutes(minutes: Long) = plus(Duration.ofMinutes(minutes))

    @Test
    fun `the default is a plain timer`() {
        assertFalse(ExsurgeSettings().stepAwareClock)
        assertEquals("plain timer", ExsurgeSettings().clockMode)
        assertEquals("step-aware clock", ExsurgeSettings(stepAwareClock = true).clockMode)
    }

    @Test
    fun `steps do not reset the plain timer`() {
        val walked = apply(sitting(), ExsurgeEvent.Walked, mondayTen.plusMinutes(10))
        assertEquals(Sitting(mondayTen), walked.memory.state)
        assertTrue(walked.notes.toString(), walked.notes.single().contains("plain timer"))
        val due = apply(walked.memory, ExsurgeEvent.Tick, mondayTen.plusMinutes(15))
        assertTrue("expected a summons, was ${due.memory.state.label()}", due.memory.state is Summoned)
    }

    @Test
    fun `the same walk resets the step-aware clock`() {
        val walked = apply(sitting(), ExsurgeEvent.Walked, mondayTen.plusMinutes(10), awareContext)
        assertEquals(
            Sitting(mondayTen.plusMinutes(10), walkedAt = mondayTen.plusMinutes(10), sitStartedAt = mondayTen),
            walked.memory.state,
        )
        assertTrue(walked.notes.toString(), walked.notes.first().contains("step-aware clock"))
    }

    @Test
    fun `five steady minutes of walking change nothing on a plain timer`() {
        val event = ExsurgeEvent.SteadyWalk(mondayTen.plusMinutes(5), 410)
        val result = apply(sitting(), event, mondayTen.plusMinutes(10))
        assertEquals(Sitting(mondayTen), result.memory.state)
        assertTrue(result.effects.none { it is Record })
        assertEquals(7, result.memory.nextSummonsId)
        assertTrue(result.notes.toString(), result.notes.single().contains("plain timer"))
    }

    @Test
    fun `a walk remembered from the step-aware clock is dropped the moment the plain timer sees it`() {
        val stale = sitting(since = mondayTen.plusMinutes(5), walkedAt = mondayTen.plusMinutes(5))
        val result = apply(stale, ExsurgeEvent.Tick, mondayTen.plusMinutes(6))
        assertEquals(Sitting(mondayTen.plusMinutes(5)), result.memory.state)
        assertNull((result.memory.state as Sitting).walkedAt)
    }

    @Test
    fun `switching to the plain timer mid-sit counts from the start of the sit again and stops showing the walk`() {
        val walked = apply(sitting(), ExsurgeEvent.Walked, mondayTen.plusMinutes(10), awareContext).memory
        val switched = apply(walked, ExsurgeEvent.SettingsChanged, mondayTen.plusMinutes(11), plainContext)
        assertEquals(Sitting(mondayTen), switched.memory.state)
        assertTrue(switched.notes.toString(), switched.notes.any { "counting from the start of the sit" in it })
    }

    @Test
    fun `after switching to the plain timer the summons comes at the start of the sit plus its length`() {
        val walked = apply(sitting(), ExsurgeEvent.Walked, mondayTen.plusMinutes(10), awareContext).memory
        val switched = apply(walked, ExsurgeEvent.SettingsChanged, mondayTen.plusMinutes(11), plainContext).memory
        assertEquals(mondayTen.plusMinutes(15), ExsurgeMachine.nextWake(switched.state, plainContext))
        val due = apply(switched, ExsurgeEvent.Tick, mondayTen.plusMinutes(15))
        assertTrue("expected a summons, was ${due.memory.state.label()}", due.memory.state is Summoned)
    }

    @Test
    fun `two walks on the step-aware clock still remember the first start of the sit`() {
        val first = apply(sitting(), ExsurgeEvent.Walked, mondayTen.plusMinutes(5), awareContext).memory
        val second = apply(first, ExsurgeEvent.Walked, mondayTen.plusMinutes(9), awareContext).memory
        assertEquals(mondayTen, (second.state as Sitting).sitStartedAt)
        val switched = apply(second, ExsurgeEvent.SettingsChanged, mondayTen.plusMinutes(10), plainContext).memory
        assertEquals(Sitting(mondayTen), switched.state)
    }

    @Test
    fun `a walk saved before the start of the sit was remembered keeps the clock where the walk left it`() {
        val stale = sitting(since = mondayTen.plusMinutes(5), walkedAt = mondayTen.plusMinutes(5))
        val result = apply(stale, ExsurgeEvent.Tick, mondayTen.plusMinutes(6))
        assertEquals(Sitting(mondayTen.plusMinutes(5)), result.memory.state)
    }

    @Test
    fun `the banner, mood and chip of a plain timer never say walking`() {
        val reset = mondayTen.plusMinutes(10)
        val state = Sitting(reset, walkedAt = reset)
        val line = bannerLineOf(state, reset.plusSeconds(30), plainContext)
        assertTrue(line.toString(), line is BannerLine.Sitting)
        assertEquals(Mood.CONTENT, moodOf(state, reset.plusSeconds(30), stepAware = false))
        assertTrue(bannerChipOf(line) is BannerChip.Countdown)
        assertEquals(RingKind.RISE_IN, ringOf(line, reset.plusSeconds(30)).kind)
    }

    @Test
    fun `the banner of a step-aware clock still says walking`() {
        val reset = mondayTen.plusMinutes(10)
        val state = Sitting(reset, walkedAt = reset)
        assertTrue(bannerLineOf(state, reset.plusSeconds(30), awareContext) is BannerLine.Walking)
        assertEquals(Mood.CHEERING, moodOf(state, reset.plusSeconds(30), stepAware = true))
    }

    @Test
    fun `the plain timer counts down its sitting length and summons exactly then`() {
        val early = apply(sitting(), ExsurgeEvent.Tick, mondayTen.plusMinutes(14))
        assertEquals(Sitting(mondayTen), early.memory.state)
        val due = apply(sitting(), ExsurgeEvent.Tick, mondayTen.plusMinutes(15))
        assertTrue(due.memory.state is Summoned)
        assertTrue(due.notes.toString(), due.notes.first().contains("15m of 15m"))
        assertTrue(due.notes.toString(), due.notes.first().contains("plain timer"))
    }

    @Test
    fun `a restarted clock says which mode it is in`() {
        val result = apply(sitting(), ExsurgeEvent.RestartClock(), mondayTen.plusMinutes(3))
        assertTrue(result.notes.toString(), result.notes.any { it.startsWith("restart clock") && "plain timer" in it })
    }

    @Test
    fun `the mode is remembered by the settings codec, and an older save reads as a plain timer`() {
        val saved = ExsurgeCodec.encodeSettings(aware)
        assertTrue(ExsurgeCodec.decodeSettings(saved).stepAwareClock)
        assertFalse(ExsurgeCodec.decodeSettings(ExsurgeCodec.encodeSettings(plain)).stepAwareClock)
        assertFalse(ExsurgeCodec.decodeSettings("""{"enabled":true,"sittingMinutes":15}""").stepAwareClock)
    }

    @Test
    fun `a change of mode shows in the settings diff`() {
        assertEquals("stepAwareClock false -> true", ExsurgeCodec.settingsDiff(plain, aware))
    }
}
