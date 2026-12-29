package com.dewijones92.totum.ui.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridForTest {
    @Test
    fun `cards stand in the shape that makes them biggest`() {
        assertEquals("upright", 2, gridFor(6, width = 328f, height = 500f, gap = 16f).columns)
        assertEquals("sideways", 6, gridFor(6, width = 740f, height = 120f, gap = 16f).columns)
        assertEquals("a tablet", 3, gridFor(6, width = 900f, height = 600f, gap = 16f).columns)
    }

    @Test
    fun `every card fits, however many there are`() {
        (1..10).forEach { count ->
            val shape = gridFor(count, width = 328f, height = 420f, gap = 16f)
            val rows = (count + shape.columns - 1) / shape.columns
            assertTrue("$count across", shape.side * shape.columns + 16f * (shape.columns - 1) <= 328.1f)
            assertTrue("$count down", shape.side * rows + 16f * (rows - 1) <= 420.1f)
        }
    }

    @Test
    fun `no cards is not an error`() {
        assertEquals(1, gridFor(0, width = 100f, height = 100f, gap = 16f).columns)
    }
}
