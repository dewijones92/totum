package com.dewijones92.totum.dailyalarms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime

class RingersTest {
    private val ringers = Ringers()
    private val half = LocalTime.of(17, 30)

    @Test
    fun `stopping one alarm leaves the other to sound`() {
        ringers.add("pickup", half)
        ringers.add("bins", half)
        assertEquals(SoundingAlarm("bins", half), ringers.latest())

        ringers.remove("bins")

        assertEquals(SoundingAlarm("pickup", half), ringers.latest())
        assertEquals(setOf("pickup"), ringers.ids)
        ringers.remove("pickup")
        assertNull(ringers.latest())
    }

    @Test
    fun `an alarm rung again is there once, and comes to the front`() {
        ringers.add("pickup", half)
        ringers.add("bins", half)
        ringers.add("pickup", half.plusMinutes(5))

        assertEquals(setOf("bins", "pickup"), ringers.ids)
        assertEquals(SoundingAlarm("pickup", half.plusMinutes(5)), ringers.latest())
    }
}
