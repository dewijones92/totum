package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Test

class CastRateTest {

    @Test
    fun `a rate every TV knows is kept, and any other becomes 48 kHz`() {
        listOf(8_000, 22_050, 44_100, 48_000).forEach { assertEquals(it, CastRate.forSource(it)) }
        listOf(7_350, 37_800, 64_000, 88_200, 96_000, 176_400, 192_000).forEach {
            assertEquals("$it", 48_000, CastRate.forSource(it))
        }
    }
}
