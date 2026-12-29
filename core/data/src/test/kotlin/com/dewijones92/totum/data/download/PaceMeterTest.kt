package com.dewijones92.totum.data.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaceMeterTest {

    private val meter = PaceMeter()

    private fun steady(seconds: LongRange, bytesPerSecond: Long = 2_000_000, total: Long? = 41_000_000) =
        seconds.map { meter.saw(it * 1_000, it * bytesPerSecond, total) }

    @Test
    fun `the speed is told after two seconds, and the time left only once it is steady`() {
        val paces = steady(0L..5L)

        assertNull(paces[1])
        assertEquals(2_000_000L, paces[2]?.bytesPerSecond)
        assertNull("too early to say how long", paces[2]?.secondsLeft)
        assertEquals(15L, paces[5]?.secondsLeft)
    }

    @Test
    fun `without a size there is no time left`() {
        assertEquals(listOf<Long?>(null), steady(0L..8L, total = null).map { it?.secondsLeft }.distinct())
    }

    @Test
    fun `one slow second moves the time left by little`() {
        val before = steady(0L..10L).last()!!

        val after = meter.saw(11_000, 20_000_000, 41_000_000)!!

        assertEquals(10L, before.secondsLeft)
        assertEquals(11L, after.secondsLeft)
    }

    @Test
    fun `one burst does not say how long the rest will take`() {
        val paces = listOf(0L, 1_000, 2_000, 3_000, 4_000, 1_000_000)
            .mapIndexed { second, bytes -> meter.saw(second * 1_000L, bytes, 2_000_000) }

        assertEquals(200_000L, paces.last()?.bytesPerSecond)
        assertNull("five seconds would be a guess", paces.last()?.secondsLeft)
    }

    @Test
    fun `fewer bytes than before is another file, so it is measured afresh`() {
        steady(0L..10L)

        assertNull(meter.saw(11_000, 100_000, 5_000_000))
        assertNull(meter.saw(12_000, 1_100_000, 5_000_000))
        assertEquals(1_000_000L, meter.saw(13_000, 2_100_000, 5_000_000)?.bytesPerSecond)
    }

    @Test
    fun `nothing coming in is no speed, and not a time without end`() {
        meter.saw(0, 5_000, 10_000)

        assertNull(meter.saw(20_000, 5_000, 10_000))
    }
}
