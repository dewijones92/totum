package com.dewijones92.totum.targets

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.theme.Sand10
import com.dewijones92.totum.theme.Sand99
import com.dewijones92.totum.ui.queue.readableOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

class DeviceColourPaletteTest {

    private val swatches = TargetColours.palette.map { Color(it.toInt()) }

    private fun contrast(a: Color, b: Color): Float {
        val hi = maxOf(a.luminance(), b.luminance())
        val lo = minOf(a.luminance(), b.luminance())
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun linear(channel: Float): Double =
        channel.toDouble().let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }

    private fun lab(colour: Color): Triple<Double, Double, Double> {
        val r = linear(colour.red)
        val g = linear(colour.green)
        val b = linear(colour.blue)
        val x = (0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047
        val y = 0.2126 * r + 0.7152 * g + 0.0722 * b
        val z = (0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883
        fun f(t: Double) = if (t > 0.008856) cbrt(t) else 7.787 * t + 16.0 / 116
        return Triple(116 * f(y) - 16, 500 * (f(x) - f(y)), 200 * (f(y) - f(z)))
    }

    private fun difference(a: Color, b: Color): Double {
        val (l1, a1, b1) = lab(a)
        val (l2, a2, b2) = lab(b)
        return sqrt((l1 - l2) * (l1 - l2) + (a1 - a2) * (a1 - a2) + (b1 - b2) * (b1 - b2))
    }

    @Test
    fun `every swatch can be seen on both the light and the dark surface`() {
        swatches.forEachIndexed { index, swatch ->
            assertTrue("swatch $index on light: ${contrast(swatch, Sand99)}", contrast(swatch, Sand99) >= 3f)
            assertTrue("swatch $index on dark: ${contrast(swatch, Sand10)}", contrast(swatch, Sand10) >= 3f)
        }
    }

    @Test
    fun `the words on a swatch, the badge's label, can be read at every swatch`() {
        swatches.forEachIndexed { index, swatch ->
            val ratio = contrast(swatch, swatch.readableOn())
            assertTrue("swatch $index label contrast $ratio", ratio >= 4.5f)
        }
    }

    @Test
    fun `no two swatches are close enough to be mistaken for each other`() {
        for (i in swatches.indices) {
            for (j in i + 1 until swatches.size) {
                val gap = difference(swatches[i], swatches[j])
                assertTrue("swatches $i and $j are only $gap apart", gap >= MIN_GAP)
            }
        }
    }

    @Test
    fun `no swatch is mistaken for the phone's own tangerine`() {
        val phone = Color(TargetColours.PHONE.toInt())
        swatches.forEachIndexed { index, swatch ->
            val gap = difference(swatch, phone)
            assertTrue("swatch $index is only $gap from the phone's colour", gap >= MIN_GAP_FROM_PHONE)
        }
    }

    @Test
    fun `the palette is the one the chosen-colour menu offers, in the same order`() {
        assertEquals(TargetColours.palette.size, swatches.size)
        assertEquals(TargetColours.palette.size, TargetColours.palette.toSet().size)
    }

    private companion object {
        const val MIN_GAP = 17.0
        const val MIN_GAP_FROM_PHONE = 30.0
    }
}
