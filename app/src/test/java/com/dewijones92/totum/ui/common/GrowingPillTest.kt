package com.dewijones92.totum.ui.common

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class GrowingPillTest {

    private fun radius(shape: RoundedCornerShape, height: Float): Float {
        val outline = shape.createOutline(Size(WIDTH, height), LayoutDirection.Ltr, Density(1f))
        return (outline as Outline.Rounded).roundRect.bottomLeftCornerRadius.x
    }

    private fun wordsClearTheCorner(shape: RoundedCornerShape, height: Float): Boolean {
        val r = radius(shape, height)
        if (WORDS_IN >= r) return true
        val across = r - WORDS_IN
        return r - sqrt(r * r - across * across) <= WORDS_UP
    }

    @Test
    fun `a button that grew keeps its corners off the last line of its words`() {
        listOf(56, 64, 72, 96).forEach { shortest ->
            (shortest..400).forEach { height ->
                val clear = wordsClearTheCorner(growingPill(shortest.dp), height.toFloat())
                assertTrue("$shortest dp button, $height dp tall", clear)
            }
        }
    }

    @Test
    fun `the full round shape cut into the words of a tall button`() {
        assertFalse(wordsClearTheCorner(CircleShape, 245f))
    }

    @Test
    fun `a button that did not grow is as round as before`() {
        assertEquals(radius(CircleShape, 96f), radius(growingPill(96.dp), 96f), 0f)
    }

    private companion object {
        const val WIDTH = 292f
        const val WORDS_IN = 24f
        const val WORDS_UP = 8f
    }
}
