package com.dewijones92.totum.clock

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import com.dewijones92.totum.theme.ClockDial
import com.dewijones92.totum.theme.ClockSun
import com.dewijones92.totum.theme.contrast
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TheDiscCanBeSeenTest {

    @Test
    fun `every colour of the disc and the sun stands out from the dial`() {
        (DiscPhase.entries.map { it.colour } + ClockSun).forEach {
            assertTrue("$it on the dial: ${contrast(it, ClockDial)}", contrast(it, ClockDial) >= SHAPE)
        }
    }

    @Test
    fun `the colours of the disc also differ for somebody who cannot tell red from green`() {
        val seen = DiscPhase.entries.map { it to withoutRedAndGreen(it.colour) }
        seen.forEachIndexed { i, (phase, one) ->
            seen.drop(i + 1).forEach { (other, two) ->
                val apart = one.zip(two).sumOf { (a, b) -> abs(a - b).toDouble() }
                assertTrue("$phase and $other are $apart apart", apart > FAR_APART)
            }
        }
    }

    private fun withoutRedAndGreen(colour: Color): List<Float> {
        val linear = colour.convert(ColorSpaces.LinearSrgb)
        val redAndGreen = RED_SHARE * linear.red + (1 - RED_SHARE) * linear.green
        return listOf(redAndGreen, linear.blue)
    }

    private companion object {
        const val SHAPE = 3f
        const val RED_SHARE = 0.29f
        const val FAR_APART = 0.15
    }
}
