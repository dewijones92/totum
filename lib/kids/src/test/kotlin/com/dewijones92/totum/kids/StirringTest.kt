package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class StirringTest {
    private val middle = Dot(0.5f, 0.5f)

    private fun spoon(turns: Double) =
        Dot((0.5 + 0.2 * cos(2 * PI * turns)).toFloat(), (0.5 + 0.2 * sin(2 * PI * turns)).toFloat())

    private fun Stirring.round(turns: Double, way: Int = 1) =
        (0..(turns * STEPS).toInt()).fold(this) { now, step -> now.to(spoon(way * step / STEPS), middle) }

    @Test
    fun `three turns are enough, whichever way they go`() {
        assertFalse(Stirring().round(2.8).done)
        assertTrue(Stirring().round(3.1).done)
        assertTrue(Stirring().round(3.1, way = -1).done)
        assertTrue(Stirring().round(1.6).round(1.6, way = -1).done)
    }

    @Test
    fun `it can be enough sooner, and it tells how far it is`() {
        val once = Stirring(enough = 1f)
        assertFalse(once.round(0.9).done)
        assertTrue(once.round(1.1).done)
        assertEquals(0.5f, Stirring(enough = 2f).round(1.0).share, 0.01f)
        assertEquals(1f, once.round(2.0).share, 0f)
    }

    @Test
    fun `a finger that is lifted and put down elsewhere has not stirred`() {
        val stirred = Stirring().round(1.0)
        val again = stirred.lifted().to(spoon(0.5), middle)
        assertEquals(stirred.turns, again.turns, 0.001f)
    }

    private companion object {
        const val STEPS = 24.0
    }
}
