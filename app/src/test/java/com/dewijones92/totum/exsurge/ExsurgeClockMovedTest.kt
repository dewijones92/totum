package com.dewijones92.totum.exsurge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime

class ExsurgeClockMovedTest {

    private val london = ZoneId.of("Europe/London")
    private var zone = london
    private var now = ZonedDateTime.of(2026, 10, 5, 10, 0, 0, 0, zone).toInstant()
    private val ports = RecordingPorts()
    private val store = InMemoryExsurgeStore()

    private fun controller() = ExsurgeController(
        store,
        ports,
        clock = { now },
        zone = { zone },
        sensorStepsAvailable = { true },
    )

    private fun ExsurgeController.turnOn() =
        updateSettings("test") { it.copy(enabled = true, stepAwareClock = true) }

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
        now = now.plus(Duration.ofMinutes(1))
        exsurge.clockMoved("system:time")
        assertEquals(sitting, exsurge.view.value.memory.state)
    }
}
