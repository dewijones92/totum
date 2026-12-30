package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Test

class TimerNewsTest {
    private val ports = FakeClockPorts()
    private var made = 0
    private val clock = ClockController(InMemoryClockStore(), ports) { "t${++made}" }

    private fun start(minutes: Int) =
        requireNotNull(clock.start(Face("A secret soup"), minutes * MINUTE, "test", askedBy = "Some app"))

    @Test
    fun `a timer that runs out is told twice, when it starts and when it ends`() {
        val id = start(1)
        clock.tell(ClockEvent.Timer(id, TimerAsk.Pause), "test")
        clock.tell(ClockEvent.Timer(id, TimerAsk.GoOn), "test")
        ports.later(MINUTE)
        clock.tell(ClockEvent.Look, "test")
        clock.tell(ClockEvent.Look, "test")
        clock.tell(ClockEvent.Remove(id), "test")
        assertEquals(listOf(TimerNews(true, MINUTE), TimerNews(false, MINUTE)), ports.told)
    }

    @Test
    fun `a timer deleted before its time ended early, and starting again is a start`() {
        val deleted = start(5)
        clock.tell(ClockEvent.Remove(deleted), "test")
        val again = start(1)
        ports.later(MINUTE)
        clock.tell(ClockEvent.Look, "test")
        clock.tell(ClockEvent.Timer(again, TimerAsk.Again), "test")
        assertEquals(
            listOf(
                TimerNews(true, 5 * MINUTE),
                TimerNews(false, 5 * MINUTE, early = true),
                TimerNews(true, MINUTE),
                TimerNews(false, MINUTE),
                TimerNews(true, MINUTE),
            ),
            ports.told,
        )
    }

    @Test
    fun `who asked for a timer stays with it and is not in the report`() {
        val id = start(5)
        assertEquals("Some app", clock.view.value.timer(id)?.askedBy)
        assertEquals("Some app", ClockCodec.decode(ClockCodec.encode(clock.view.value)).timer(id)?.askedBy)
        assertEquals(emptyList<String>(), clock.diagnostics.values.filter { "Some app" in it || "soup" in it })
    }

    @Test
    fun `a timer that was finished early ended early`() {
        val id = start(5)
        clock.tell(ClockEvent.Timer(id, TimerAsk.Finish), "test")
        assertEquals(TimerNews(false, 5 * MINUTE, early = true), ports.told.last())
    }
}
