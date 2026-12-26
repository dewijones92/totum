package com.dewijones92.totum.ui.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartLabelsFitTheirBarsTest {

    @Test
    fun `with room to spare a day has eight labels and a week has all seven`() {
        assertEquals(listOf(0, 3, 6, 9, 12, 15, 18, 21), labelsShown(24, room = 600f, eachNeeds = 20f).toList())
        assertEquals((0..6).toList(), labelsShown(7, room = 600f, eachNeeds = 30f).toList())
    }

    @Test
    fun `wider words leave more of them out, and those shown never touch`() {
        for (bars in listOf(1, 7, 24, 31, 90)) {
            for (needs in listOf(5f, 18f, 40f, 90f, 500f)) {
                val shown = labelsShown(bars, room = 288f, eachNeeds = needs).toList()
                assertEquals("the first is always there", 0, shown.first())
                val apart = shown.zipWithNext { a, b -> (b - a) * 288f / bars }
                assertTrue("$bars bars, $needs each: $shown", apart.all { it >= needs - 0.01f })
            }
        }
    }

    @Test
    fun `no bars and no room are no trouble`() {
        assertEquals(emptyList<Int>(), labelsShown(0, room = 288f, eachNeeds = 20f).toList())
        assertEquals(listOf(0), labelsShown(24, room = 0f, eachNeeds = 20f).toList())
    }
}
