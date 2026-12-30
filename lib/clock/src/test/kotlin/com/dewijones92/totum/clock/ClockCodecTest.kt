package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Test

class ClockCodecTest {

    @Test
    fun `everything comes back as it was`() {
        val clock = Clock()
        clock.start("runs", 20)
        clock.start("stands", 10)
        clock.ask("stands", TimerAsk.Pause)
        clock.start("over", 1)
        clock.wait(MINUTE)
        clock.tell(ClockEvent.OnStopwatch(StopwatchAsk.START))
        clock.tell(ClockEvent.Choose(ClockChoices(keepScreenOn = false, dim = true)))
        assertEquals(clock.memory, ClockCodec.decode(ClockCodec.encode(clock.memory)))
    }

    @Test
    fun `what an earlier version kept is still read`() {
        val paused = """{"type":"paused","leftMs":5,"fullMs":9}"""
        val text = """{"timers":[{"id":"a","face":{},"lengthMs":60000,"state":$paused}],"unknown":1}"""
        val memory = ClockCodec.decode(text)
        assertEquals(TimerState.Paused(5, 9), memory.timers.single().state)
        assertEquals(listOf(ReadyTimer.MEAL), memory.ready)
    }
}
