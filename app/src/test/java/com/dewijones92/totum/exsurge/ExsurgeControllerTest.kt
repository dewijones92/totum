package com.dewijones92.totum.exsurge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class ExsurgeControllerTest {

    private val london = ZoneId.of("Europe/London")
    private var zone = london
    private var now = ZonedDateTime.of(2026, 10, 5, 10, 0, 0, 0, zone).toInstant()
    private val ports = RecordingPorts()
    private val store = InMemoryExsurgeStore()

    private fun controller(steps: Boolean = true, maxOutcomes: Int = 5000) =
        ExsurgeController(
            store,
            ports,
            clock = { now },
            zone = { zone },
            sensorStepsAvailable = { steps },
            maxOutcomes = maxOutcomes,
        )

    private fun advance(minutes: Long = 0, seconds: Long = 0) {
        now = now.plus(Duration.ofMinutes(minutes)).plusSeconds(seconds)
    }

    private fun ExsurgeController.turnOn(change: ExsurgeSettings.() -> ExsurgeSettings = { this }) =
        updateSettings("test") { it.copy(enabled = true, stepAwareClock = true).change() }

    private fun ExsurgeController.turnOnPlain(change: ExsurgeSettings.() -> ExsurgeSettings = { this }) =
        updateSettings("test") { it.copy(enabled = true, stepAwareClock = false).change() }

    @Test
    fun `turning it on starts the clock and arms an alarm for thirty minutes`() {
        val exsurge = controller()
        exsurge.turnOn()
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.Sitting)
        assertEquals(now.plus(Duration.ofMinutes(30)), ports.wakes.last())
        assertTrue(store.settings.enabled)
    }

    @Test
    fun `a whole break, from summons to liber es`() {
        val exsurge = controller()
        exsurge.turnOn()
        advance(minutes = 30)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        assertEquals(
            TakeoverRequest(1, 1, snoozeMinutes = 5, overOtherApps = true),
            ports.takeovers.single()
        )
        assertEquals(listOf(Cue.SUMMON), ports.cues)

        advance(seconds = 20)
        exsurge.dispatch(ExsurgeEvent.Go, "takeover")
        assertEquals(1, ports.opened)
        assertEquals(1, ports.pauses)

        exsurge.onStepCounter(1000)
        exsurge.onStepCounter(1021)
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.OnBreak)

        advance(minutes = 3)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        advance(minutes = 2)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        assertEquals(listOf(Cue.SUMMON, Cue.GO, Cue.RISEN, Cue.TWO_MINUTES, Cue.FREE), ports.cues)
        assertEquals(1, ports.resumes)
        assertEquals(OutcomeKind.COMPLETED, store.outcomes.single().kind)
        assertEquals(21, store.outcomes.single().steps)
        assertEquals(1, exsurge.view.value.stats.today.completed)
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.Sitting)
    }

    @Test
    fun `steps already counted when GO is pressed are the baseline, not the first reading after it`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.onStepCounter(1000)
        advance(minutes = 30)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        exsurge.dispatch(ExsurgeEvent.Go, "takeover")
        exsurge.onStepCounter(1020)
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.OnBreak)
    }

    @Test
    fun `laurels trimmed out of the history are archived, so they never go down`() {
        store.outcomes = (1L..3L).map {
            BreakOutcome(it, now.minus(Duration.ofDays(1)), now.minus(Duration.ofDays(1)), OutcomeKind.COMPLETED, 0)
        }
        val exsurge = controller(steps = false, maxOutcomes = 3)
        exsurge.turnOn()
        advance(minutes = 30)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        exsurge.dispatch(ExsurgeEvent.Skip, "takeover")
        assertEquals(3, store.outcomes.size)
        assertEquals(1, store.memory.archivedLaurels)
        assertEquals(3, exsurge.view.value.stats.laurels)
    }

    @Test
    fun `continue Totum seeds the walking baseline and completes the ordinary break`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.onStepCounter(1000)
        advance(minutes = 30)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        exsurge.dispatch(ExsurgeEvent.ContinueTotum, "takeover")
        assertEquals(1, ports.continued)
        assertEquals(0, ports.pauses)
        assertEquals(0, ports.opened)
        assertEquals(1000L, (exsurge.view.value.memory.state as ExsurgeState.Rising).baselineSteps)
        exsurge.onStepCounter(1020)
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.OnBreak)
        advance(minutes = 5)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        assertEquals(OutcomeKind.COMPLETED, store.outcomes.single().kind)
        assertFalse(store.outcomes.single().practised)
        assertTrue(store.outcomes.single().credited)
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.Sitting)
        assertEquals(now.plus(Duration.ofMinutes(30)), ports.wakes.last())
    }

    @Test
    fun `continue Totum completes a disabled one-off and duplicate presses do not resume twice`() {
        val exsurge = controller(steps = false)
        exsurge.dispatch(ExsurgeEvent.SummonNow, "banner")
        exsurge.dispatch(ExsurgeEvent.ContinueTotum, "takeover")
        exsurge.dispatch(ExsurgeEvent.ContinueTotum, "takeover")
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.OnBreak)
        assertEquals(1, ports.continued)
        assertEquals(0, ports.pauses)
        advance(minutes = 5)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        assertEquals(ExsurgeState.Off, exsurge.view.value.memory.state)
        assertFalse(store.settings.enabled)
        assertFalse(store.outcomes.single().practised)
        assertEquals(null, ports.wakes.last())
    }

    @Test
    fun `just walk never opens the language app`() {
        val exsurge = controller()
        exsurge.turnOn()
        advance(minutes = 30)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        exsurge.dispatch(ExsurgeEvent.JustWalk, "takeover")
        assertEquals(0, ports.opened)
        assertEquals(1, ports.pauses)
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.Rising)
    }

    @Test
    fun `a snoozed summons comes back and can be snoozed again`() {
        val exsurge = controller()
        exsurge.turnOn()
        advance(minutes = 30)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        exsurge.dispatch(ExsurgeEvent.Snooze, "takeover")
        advance(minutes = 5)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        exsurge.dispatch(ExsurgeEvent.Snooze, "takeover")
        advance(minutes = 5)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        exsurge.dispatch(ExsurgeEvent.Snooze, "takeover")
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.Snoozed)
        assertEquals(3, ports.hides)
    }

    @Test
    fun `walking while sitting resets the clock`() {
        val exsurge = controller()
        exsurge.turnOn()
        val sitStartedAt = now
        advance(minutes = 20)
        exsurge.onStepCounter(5000)
        advance(minutes = 2)
        exsurge.onStepCounter(5120)
        assertEquals(
            ExsurgeState.Sitting(now, walkedAt = now, sitStartedAt = sitStartedAt),
            exsurge.view.value.memory.state,
        )
        assertEquals(now.plus(Duration.ofMinutes(30)), ports.wakes.last())
    }

    @Test
    fun `walking does not reset a plain timer, which counts down and summons on time`() {
        val exsurge = controller()
        exsurge.turnOnPlain { copy(sittingMinutes = 15) }
        val since = now
        advance(minutes = 5)
        exsurge.onStepCounter(5000)
        advance(minutes = 2)
        exsurge.onStepCounter(5120)
        advance(minutes = 2)
        exsurge.onStepCounter(5260)
        assertEquals(ExsurgeState.Sitting(since), exsurge.view.value.memory.state)
        assertEquals(since.plus(Duration.ofMinutes(15)), ports.wakes.last())
        assertTrue(exsurge.view.value.banner is BannerLine.Sitting)
        assertEquals(Mood.CONTENT, exsurge.view.value.mood)

        now = since.plus(Duration.ofMinutes(15))
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.Summoned)
    }

    @Test
    fun `five steady minutes of walking change nothing on a plain timer`() {
        val exsurge = controller()
        exsurge.turnOnPlain()
        val since = now
        exsurge.onStepCounter(stepTotal)
        exsurge.walk(seconds = 6 * 60, perMinute = 84)
        assertTrue(store.outcomes.isEmpty())
        assertEquals(ExsurgeState.Sitting(since), exsurge.view.value.memory.state)
        assertEquals(0, exsurge.view.value.steadyMinutes)
        assertTrue(Cue.FREE !in ports.cues)
    }

    @Test
    fun `the clock mode is remembered, and a new controller reads it back`() {
        val first = controller()
        first.turnOnPlain()
        assertFalse(store.settings.stepAwareClock)
        first.updateSettings("settings page: switch exsurge_settings_step_aware") { it.copy(stepAwareClock = true) }
        assertTrue(store.settings.stepAwareClock)
        assertTrue(controller().view.value.settings.stepAwareClock)
        assertEquals("step-aware clock", controller().diagnostics.getValue("exsurge.clockMode"))
        first.updateSettings("settings page: switch exsurge_settings_step_aware") { it.copy(stepAwareClock = false) }
        assertEquals("plain timer", controller().diagnostics.getValue("exsurge.clockMode"))
        assertTrue(first.settingsHistory.any { it.diff.contains("stepAwareClock false -> true") })
    }

    @Test
    fun `switching to the plain timer after a walk puts the sitting banner back at once`() {
        val exsurge = controller()
        exsurge.turnOn()
        advance(minutes = 10)
        exsurge.onStepCounter(5000)
        advance(minutes = 2)
        exsurge.onStepCounter(5120)
        assertTrue(exsurge.view.value.banner is BannerLine.Walking)
        exsurge.updateSettings("test") { it.copy(stepAwareClock = false) }
        assertTrue(exsurge.view.value.banner is BannerLine.Sitting)
        assertEquals(Mood.CONTENT, exsurge.view.value.mood)
        assertEquals(0, exsurge.view.value.steadyMinutes)
    }

    @Test
    fun `a flushed buffer of steps spread over 25 minutes is not a walk in the last five`() {
        val exsurge = controller()
        exsurge.turnOn()
        val since = now
        exsurge.onStepCounter(5000, at = since)
        advance(minutes = 30)
        (1..5).forEach { i -> exsurge.onStepCounter(5000L + i * 20, at = since.plus(Duration.ofMinutes(5L * i))) }
        assertEquals(ExsurgeState.Sitting(since), exsurge.view.value.memory.state)
    }

    @Test
    fun `steps below the walking threshold do not reset the clock`() {
        val exsurge = controller()
        exsurge.turnOn()
        val since = now
        advance(minutes = 20)
        exsurge.onStepCounter(5000)
        exsurge.onStepCounter(5040)
        assertEquals(ExsurgeState.Sitting(since), exsurge.view.value.memory.state)
    }

    @Test
    fun `quiet office buzzes but never speaks`() {
        val exsurge = controller()
        exsurge.turnOn { copy(quietOffice = true) }
        advance(minutes = 30)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        assertTrue(ports.cues.isEmpty())
        assertEquals(listOf(Haptic.SUMMONS), ports.haptics)
    }

    @Test
    fun `the tenth laurel is announced as a promotion`() {
        store.outcomes = (1L..9L).map {
            BreakOutcome(it, now.minus(Duration.ofDays(1)), now.minus(Duration.ofDays(1)), OutcomeKind.COMPLETED, 0)
        }
        val exsurge = controller(steps = false)
        exsurge.turnOn()
        advance(minutes = 30)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        exsurge.dispatch(ExsurgeEvent.Go, "takeover")
        advance(minutes = 5)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        assertEquals(listOf(Cue.FREE, Cue.PROMOTED), ports.cues.takeLast(2))
        assertEquals(Rank.LEGIONARIUS, exsurge.view.value.stats.rank)
    }

    @Test
    fun `a new controller picks up where the old one left off`() {
        val first = controller()
        first.turnOn()
        advance(minutes = 30)
        first.dispatch(ExsurgeEvent.Tick, "alarm")
        val second = controller()
        assertTrue(second.view.value.memory.state is ExsurgeState.Summoned)
        assertTrue(second.view.value.settings.enabled)
    }

    @Test
    fun `simulated steps make the sensor count as present`() {
        val exsurge = controller(steps = false)
        assertFalse(exsurge.view.value.stepsAvailable)
        exsurge.simulateSteps(10)
        assertTrue(exsurge.view.value.stepsAvailable)
    }

    @Test
    fun `turning it off cancels the summons and leaves only the next reminder`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.updateSettings("test") { it.copy(enabled = false) }
        assertEquals(exsurge.view.value.settings.nextActiveStart(now, zone), ports.wakes.last())
        assertEquals(ExsurgeState.Off, exsurge.view.value.memory.state)
    }

    @Test
    fun `turned off it stays off, and reminds once when the next active hours start`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.updateSettings("test") { it.copy(enabled = false) }
        val first = exsurge.view.value.settings.nextActiveStart(now, zone)!!
        assertEquals(first, ports.wakes.last())

        now = first
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")

        assertFalse(exsurge.view.value.settings.enabled)
        assertEquals(ExsurgeState.Off, exsurge.view.value.memory.state)
        assertEquals(1, ports.reminders)
        assertEquals(exsurge.view.value.settings.nextActiveStart(first, zone), ports.wakes.last())
    }

    @Test
    fun `asleep until nine, a flight to Tokyo waits for nine there`() {
        val exsurge = controller()
        exsurge.turnOn()
        now = ZonedDateTime.of(2026, 10, 5, 20, 0, 0, 0, london).toInstant()
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        val atHome = exsurge.view.value.settings.nextActiveStart(now, london)
        assertEquals(atHome, (exsurge.view.value.memory.state as ExsurgeState.Dormant).resumesAt)

        zone = ZoneId.of("Asia/Tokyo")
        exsurge.clockMoved("system:zone")

        val there = exsurge.view.value.settings.nextActiveStart(now, zone)
        assertNotEquals(atHome, there)
        assertEquals(there, (exsurge.view.value.memory.state as ExsurgeState.Dormant).resumesAt)
        assertEquals(there, ports.wakes.last())
        assertEquals(emptyList<TakeoverRequest>(), ports.takeovers)
    }

    @Test
    fun `switched off, the morning reminder moves with the clock and is not sent on landing`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.updateSettings("test") { it.copy(enabled = false) }
        val atHome = ports.wakes.last()

        zone = ZoneId.of("America/New_York")
        exsurge.clockMoved("system:zone")

        val there = exsurge.view.value.settings.nextActiveStart(now, zone)
        assertNotEquals(atHome, there)
        assertEquals(there, ports.wakes.last())
        assertEquals(there!!.toEpochMilli(), store.settings.remindAtEpochMs)
        assertEquals(0, ports.reminders)
        assertEquals(ExsurgeState.Off, exsurge.view.value.memory.state)
    }

    @Test
    fun `a reminder already due when the clock moves is still sent, once`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.updateSettings("test") { it.copy(enabled = false) }
        now = ports.wakes.last()!!.plusSeconds(60)

        exsurge.clockMoved("system:time")

        assertEquals(1, ports.reminders)
    }

    @Test
    fun `a clock put right by a minute leaves a sitting alone`() {
        val exsurge = controller()
        exsurge.turnOn()
        val sitting = exsurge.view.value.memory.state
        advance(minutes = 1)
        exsurge.clockMoved("system:time")
        assertEquals(sitting, exsurge.view.value.memory.state)
    }

    @Test
    fun `an unchanged setting is not re-dispatched`() {
        val exsurge = controller()
        exsurge.turnOn()
        val published = ports.views
        exsurge.updateSettings("test") { it }
        assertEquals(published, ports.views)
    }

    @Test
    fun `the diagnostics block names state, next wake and settings`() {
        val exsurge = controller()
        exsurge.turnOn()
        val diagnostics = exsurge.diagnostics
        assertEquals("sitting", diagnostics["exsurge.state"])
        assertEquals(now.plus(Duration.ofMinutes(30)).toString(), diagnostics["exsurge.nextWake"])
        assertTrue(diagnostics.getValue("exsurge.lastEvent").startsWith("SettingsChanged from test"))
        assertTrue(diagnostics.getValue("exsurge.settings").contains("sittingMinutes=30"))
    }

    @Test
    fun `each settings change is kept with its source, field diff and time`() {
        val exsurge = controller()
        exsurge.turnOn()
        advance(minutes = 5)
        exsurge.updateSettings("settings") { it.copy(activeDays = emptySet(), startMinuteOfDay = 480) }

        val last = exsurge.settingsHistory.last()
        assertEquals("settings", last.source)
        assertEquals(now.toEpochMilli(), last.atEpochMs)
        assertTrue(last.diff, last.diff.contains("activeDays"))
        assertTrue(last.diff, last.diff.contains("startMinuteOfDay 540 -> 480"))
        assertFalse(last.diff, last.diff.contains("sittingMinutes"))
        assertEquals(listOf("test", "settings"), exsurge.settingsHistory.map { it.source })
    }

    @Test
    fun `an unchanged settings write leaves no history`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.updateSettings("tile") { it }
        assertEquals(listOf("test"), exsurge.settingsHistory.map { it.source })
    }

    @Test
    fun `only the last twenty changes are kept`() {
        val exsurge = controller()
        exsurge.turnOn()
        repeat(25) { n -> exsurge.updateSettings("change $n") { it.copy(snoozeMinutes = 6 + n) } }
        assertEquals(20, exsurge.settingsHistory.size)
        assertEquals("change 24", exsurge.settingsHistory.last().source)
        assertEquals("change 5", exsurge.settingsHistory.first().source)
    }

    @Test
    fun `the history survives a controller restart and is in the diagnostics block`() {
        controller().apply {
            turnOn()
            updateSettings("takeover chip") { it.copy(breakMinutes = 10) }
        }
        val reloaded = controller()
        assertEquals(listOf("test", "takeover chip"), reloaded.settingsHistory.map { it.source })
        val text = reloaded.diagnostics.getValue("exsurge.settingsHistory")
        assertTrue(text, text.contains("takeover chip: breakMinutes 5 -> 10"))
    }

    @Test
    fun `a change made behind the controller's back is noticed at start-up`() {
        controller().turnOn()
        store.settings = store.settings.copy(activeDays = emptySet(), startMinuteOfDay = 480)

        val noticed = controller().settingsHistory.last()
        assertEquals(SettingsLog.STARTUP_SOURCE, noticed.source)
        assertTrue(noticed.diff, noticed.diff.contains("activeDays"))
        assertTrue(noticed.diff, noticed.diff.contains("startMinuteOfDay 540 -> 480"))
    }

    @Test
    fun `an unchanged start-up adds nothing to the history`() {
        controller().turnOn()
        assertEquals(listOf("test"), controller().settingsHistory.map { it.source })
    }

    @Test
    fun `restart while off survives a controller restart and returns to off after a snoozed break`() {
        val first = controller(steps = false)
        first.dispatch(ExsurgeEvent.RestartClock(), "banner")
        assertEquals(ExsurgeState.Sitting(now, oneOff = true), first.view.value.memory.state)
        assertFalse(store.settings.enabled)
        assertEquals(now.plus(Duration.ofMinutes(30)), ports.wakes.last())
        advance(minutes = 30)
        val restored = controller(steps = false)
        restored.dispatch(ExsurgeEvent.Tick, "alarm")
        assertTrue(restored.view.value.memory.state is ExsurgeState.Summoned)
        restored.dispatch(ExsurgeEvent.Snooze, "notification")
        advance(minutes = 5)
        restored.dispatch(ExsurgeEvent.Tick, "alarm")
        restored.dispatch(ExsurgeEvent.JustWalk, "notification")
        assertTrue(restored.view.value.memory.state is ExsurgeState.OnBreak)
        advance(minutes = 5)
        restored.dispatch(ExsurgeEvent.Tick, "alarm")
        assertEquals(ExsurgeState.Off, restored.view.value.memory.state)
        assertFalse(store.settings.enabled)
        assertEquals(null, ports.wakes.last())
        assertEquals(1L, store.outcomes.single().summonsId)
        assertEquals(OutcomeKind.COMPLETED, store.outcomes.single().kind)
        assertEquals(1, ports.resumes)
    }

    @Test
    fun `summon now while off does not turn the regular schedule on`() {
        val exsurge = controller()
        exsurge.dispatch(ExsurgeEvent.SummonNow, "banner")
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.Summoned)
        assertFalse(store.settings.enabled)
        exsurge.dispatch(ExsurgeEvent.Skip, "notification")
        assertEquals(ExsurgeState.Off, exsurge.view.value.memory.state)
        assertEquals(null, ports.wakes.last())
        assertFalse(store.settings.enabled)
    }

    @Test
    fun `changing settings keeps an off one-off but explicitly switching off cancels an enabled one-off`() {
        val exsurge = controller()
        exsurge.dispatch(ExsurgeEvent.RestartClock(), "banner")
        advance(minutes = 5)
        exsurge.updateSettings("test") { it.copy(quietOffice = true) }
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.Sitting)
        now = now.plus(Duration.ofHours(10))
        exsurge.turnOn()
        exsurge.dispatch(ExsurgeEvent.SummonNow, "banner")
        exsurge.updateSettings("test") { it.copy(enabled = false) }
        assertEquals(ExsurgeState.Off, exsurge.view.value.memory.state)
        assertEquals(exsurge.view.value.settings.nextActiveStart(now, zone), ports.wakes.last())
    }

    @Test
    fun `a manual break while off counts steps and resumes playback`() {
        val exsurge = controller()
        exsurge.onStepCounter(1_000)
        exsurge.dispatch(ExsurgeEvent.SummonNow, "banner")
        exsurge.dispatch(ExsurgeEvent.JustWalk, "notification")
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.Rising)
        exsurge.onStepCounter(1_020)
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.OnBreak)
        advance(minutes = 5)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        assertEquals(ExsurgeState.Off, exsurge.view.value.memory.state)
        assertTrue(store.outcomes.single().credited)
        assertEquals(1, ports.pauses)
        assertEquals(1, ports.resumes)
    }

    @Test
    fun `an unanswered manual summons while off returns to off without another alarm`() {
        val exsurge = controller()
        exsurge.dispatch(ExsurgeEvent.SummonNow, "banner")
        advance(minutes = 3)
        exsurge.dispatch(ExsurgeEvent.Tick, "alarm")
        assertEquals(ExsurgeState.Off, exsurge.view.value.memory.state)
        assertEquals(OutcomeKind.MISSED, store.outcomes.single().kind)
        assertEquals(null, ports.wakes.last())
    }

    private var stepTotal = 1_000L

    private fun ExsurgeController.walk(seconds: Long, perMinute: Int) {
        var carried = 0.0
        repeat((seconds / WALK_READING_EVERY_S).toInt()) {
            advance(seconds = WALK_READING_EVERY_S)
            carried += perMinute * WALK_READING_EVERY_S / SECONDS_PER_MINUTE
            val whole = carried.toLong()
            stepTotal += whole
            carried -= whole
            onStepCounter(stepTotal)
        }
    }

    @Test
    fun `five steady minutes of walking while sitting are a finished break with a laurel and a fresh clock`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.onStepCounter(stepTotal)
        exsurge.walk(seconds = 5 * 60 + 10, perMinute = 84)

        val outcome = store.outcomes.single()
        assertEquals(OutcomeKind.COMPLETED, outcome.kind)
        assertTrue(outcome.credited)
        assertFalse(outcome.practised)
        assertTrue(outcome.steps >= 5 * 40)
        assertEquals(1, exsurge.view.value.stats.today.completed)
        assertEquals(5L, exsurge.view.value.stats.today.minutesStanding)
        assertEquals(1, exsurge.view.value.stats.laurels)
        assertTrue(Cue.FREE in ports.cues)
        assertTrue(Haptic.STEPS_ACCEPTED in ports.haptics)
        val state = exsurge.view.value.memory.state as ExsurgeState.Sitting
        assertEquals(OutcomeKind.COMPLETED, state.after)
        assertEquals(5, exsurge.view.value.steadyMinutes)
    }

    @Test
    fun `walking on after the credit earns no second laurel while the walk goes on`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.onStepCounter(stepTotal)
        exsurge.walk(seconds = 12 * 60, perMinute = 84)

        assertEquals(1, store.outcomes.size)
        assertEquals(1, exsurge.view.value.stats.laurels)
        exsurge.walk(seconds = 70, perMinute = 0)
        exsurge.walk(seconds = 5 * 60 + 10, perMinute = 84)
        assertEquals(2, store.outcomes.size)
    }

    @Test
    fun `four minutes of walking are not a break, and the banner counts the steady minutes`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.onStepCounter(stepTotal)
        exsurge.walk(seconds = 4 * 60 + 40, perMinute = 84)

        assertTrue(store.outcomes.isEmpty())
        assertEquals(4, exsurge.view.value.steadyMinutes)
        val line = exsurge.view.value.banner as BannerLine.Walking
        assertEquals(4, line.steadyMinutes)
        assertEquals(5, line.steadyNeeded)
        assertTrue(line.resetAgo < Duration.ofMinutes(2))
    }

    @Test
    fun `a gap in the walking starts the five minutes again`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.onStepCounter(stepTotal)
        exsurge.walk(seconds = 3 * 60, perMinute = 84)
        advance(seconds = 90)
        exsurge.walk(seconds = 4 * 60 + 40, perMinute = 84)
        assertTrue(store.outcomes.isEmpty())
        exsurge.walk(seconds = 40, perMinute = 84)
        assertEquals(1, store.outcomes.size)
    }

    @Test
    fun `a manual one-off clock with the schedule off earns nothing for a steady walk`() {
        val exsurge = controller()
        exsurge.updateSettings("test") { it.copy(stepAwareClock = true) }
        exsurge.dispatch(ExsurgeEvent.RestartClock(), "banner")
        exsurge.onStepCounter(stepTotal)
        exsurge.walk(seconds = 6 * 60, perMinute = 84)

        assertTrue(store.outcomes.isEmpty())
        assertFalse(Cue.FREE in ports.cues)
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.Sitting)
        assertEquals(0, exsurge.view.value.steadyMinutes)
    }

    @Test
    fun `a summons that arrives mid-walk drops the stretch`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.onStepCounter(stepTotal)
        exsurge.walk(seconds = 3 * 60, perMinute = 84)
        assertTrue(exsurge.view.value.steadyMinutes >= 2)
        exsurge.dispatch(ExsurgeEvent.SummonNow, "banner")
        assertEquals(0, exsurge.view.value.steadyMinutes)
        assertTrue(store.outcomes.isEmpty())
    }

    @Test
    fun `the diagnostics block says how far a steady walk has got`() {
        val exsurge = controller()
        exsurge.turnOn()
        exsurge.onStepCounter(stepTotal)
        exsurge.walk(seconds = 2 * 60 + 10, perMinute = 84)
        val text = exsurge.diagnostics.getValue("exsurge.steadyWalk")
        assertTrue(text, text.startsWith("2 of 5 steady minutes (at least 40 steps a minute)"))
    }

    @Test
    fun `an enabled flag that flips back within two seconds says so in the history`() {
        val exsurge = controller()
        exsurge.updateSettings("settings page: enabled switch") { it.copy(enabled = true) }
        now = now.plusMillis(400)
        exsurge.updateSettings("settings page: enabled switch") { it.copy(enabled = false) }
        now = now.plusSeconds(30)
        exsurge.updateSettings("settings page: enabled switch") { it.copy(enabled = true) }

        val sources = exsurge.settingsHistory.map { it.source }
        assertEquals("settings page: enabled switch", sources.first())
        assertTrue(sources[1], sources[1].contains("enabled flipped back 400 ms after the switch to true"))
        assertTrue(sources[1], sources[1].contains("from settings page: enabled switch"))
        assertEquals("settings page: enabled switch", sources[2])
    }

    private class RecordingPorts : ExsurgePorts {
        var reminders = 0
        val wakes = mutableListOf<Instant?>()
        val takeovers = mutableListOf<TakeoverRequest>()
        val cues = mutableListOf<Cue>()
        val haptics = mutableListOf<Haptic>()
        var hides = 0
        var opened = 0
        var pauses = 0
        var resumes = 0
        var continued = 0
        var views = 0

        override fun scheduleWake(at: Instant?) {
            wakes += at
        }
        override fun showTakeover(request: TakeoverRequest) {
            takeovers += request
        }
        override fun hideTakeover() {
            hides++
        }
        override fun speak(cue: Cue, summonsId: Long, volumePercent: Int) {
            cues += cue
        }
        override fun buzz(haptic: Haptic) {
            haptics += haptic
        }
        override fun openDestination(settings: ExsurgeSettings): Boolean {
            opened++
            return true
        }
        override fun pausePlayback(): Boolean {
            pauses++
            return true
        }
        override fun resumePlayback(): String {
            resumes++
            return "resumed"
        }
        override fun continueTotum(): String {
            continued++
            return "continued"
        }
        override fun remindItIsOff() {
            reminders++
        }

        override fun viewChanged(view: ExsurgeView) {
            views++
        }
    }

    private companion object {
        const val WALK_READING_EVERY_S = 5L
        const val SECONDS_PER_MINUTE = 60.0
    }
}
