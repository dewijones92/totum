package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadyMadeTimersTest {
    private val clock = Clock()
    private val teeth = ReadyTimer("teeth", Face("Teeth", "🪥"), 2 * MINUTE)

    private fun ids() = clock.memory.ready.map { it.id }

    @Test
    fun `a meal of twenty minutes is there, and a new length for it is kept`() {
        assertEquals(listOf(ReadyTimer.MEAL), clock.memory.ready)
        clock.tell(ClockEvent.KeepReady(ReadyTimer.MEAL.copy(lengthMs = 25 * MINUTE)))
        assertEquals(25 * MINUTE, clock.memory.readyTimer(ReadyTimer.MEAL_ID)?.lengthMs)
        assertEquals(listOf("meal"), ids())
    }

    @Test
    fun `own ones are made, sorted, deleted and put back in their place`() {
        clock.tell(ClockEvent.KeepReady(teeth))
        clock.tell(ClockEvent.KeepReady(teeth.copy(id = "nap")))
        clock.tell(ClockEvent.MoveReady("nap", toPlaceOf = "meal"))
        assertEquals(listOf("nap", "meal", "teeth"), ids())
        clock.tell(ClockEvent.DeleteReady("meal"))
        assertEquals(listOf("nap", "teeth"), ids())
        clock.tell(ClockEvent.KeepReady(ReadyTimer.MEAL, place = 1))
        assertEquals(listOf("nap", "meal", "teeth"), ids())
        clock.tell(ClockEvent.MoveReady("nap", toPlaceOf = "gone"))
        assertEquals(listOf("nap", "meal", "teeth"), ids())
    }

    @Test
    fun `a name is kept on one line and within bounds, and no emoji becomes an hourglass`() {
        clock.tell(ClockEvent.KeepReady(teeth.copy(face = Face("  Brush\n your   teeth " + "x".repeat(200), " "))))
        val face = clock.memory.ready.last().face
        assertTrue(face.name.startsWith("Brush your teeth x"))
        assertEquals(Face.MAX_NAME, face.name.length)
        assertEquals(Face.NO_EMOJI, face.emoji)
        assertTrue(clock.tell(ClockEvent.KeepReady(teeth.copy(id = "zero", lengthMs = 0))).refused)
    }

    @Test
    fun `the lengths used last come first, each once`() {
        clock.start("a", 10)
        clock.start("b", 7)
        clock.start("c", 10)
        assertEquals(
            listOf(10, 7, 1, 3, 5, 15, 20, 30, 60),
            TimerLengths.offered(clock.memory.recentLengthsMs).map { (it / MINUTE).toInt() },
        )
    }

    @Test
    fun `a restore adds what is missing and takes nothing away`() {
        clock.tell(ClockEvent.KeepReady(teeth))
        val saved = ClockKept(
            listOf(ReadyTimer.MEAL.copy(lengthMs = 25 * MINUTE), teeth.copy(lengthMs = MINUTE), teeth.copy(id = "nap")),
            listOf(7 * MINUTE),
            ClockChoices(endSoundSeconds = 9_999),
        )
        val text = ClockCodec.encodeKept(
            ClockMemory(ready = saved.ready, recentLengthsMs = saved.recentLengthsMs, choices = saved.choices),
        )
        clock.tell(ClockEvent.Restore(ClockCodec.decodeKept(text)))
        assertEquals(listOf("meal", "teeth", "nap"), ids())
        assertEquals(listOf(25 * MINUTE, 2 * MINUTE, 2 * MINUTE), clock.memory.ready.map { it.lengthMs })
        assertEquals(listOf(7 * MINUTE), clock.memory.recentLengthsMs)
        assertEquals(ClockChoices.END_SOUND_SECONDS.last, clock.memory.choices.endSoundSeconds)
    }

    @Test
    fun `a ready-made timer that still counts is found again, and one that has ended is not`() {
        clock.tell(ClockEvent.StartNew("a", ReadyTimer.MEAL.face, MINUTE, ReadyTimer.MEAL_ID))
        assertEquals("a", clock.memory.going(ReadyTimer.MEAL_ID)?.id)
        clock.wait(MINUTE)
        assertEquals(null, clock.memory.going(ReadyTimer.MEAL_ID))
    }
}
