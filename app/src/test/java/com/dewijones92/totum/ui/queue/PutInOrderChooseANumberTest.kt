package com.dewijones92.totum.ui.queue

import androidx.compose.runtime.mutableStateOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PutInOrderChooseANumberTest {

    private fun numbering(vararg first: String) =
        OrderPicks("this phone", mutableStateOf(null)).apply { begin(first.toList(), "test") }

    @Test
    fun `an unnumbered row given 2 takes 2 and the rows from 2 on move down one`() {
        val picks = numbering("x", "y", "z")

        picks.place("w", 2)

        assertEquals(listOf("x", "w", "y", "z"), picks.ids)
    }

    @Test
    fun `a numbered row moved up to 1 pushes the rows it passes down one`() {
        val picks = numbering("x", "w", "y", "z")

        picks.place("z", 1)

        assertEquals(listOf("z", "x", "w", "y"), picks.ids)
    }

    @Test
    fun `a numbered row moved down to 3 pulls the rows it passes up one`() {
        val picks = numbering("x", "y", "z", "w")

        picks.place("x", 3)

        assertEquals(listOf("y", "z", "x", "w"), picks.ids)
    }

    @Test
    fun `an unnumbered row can take the next number, after every numbered row`() {
        val picks = numbering("x", "y")

        picks.place("w", 3)

        assertEquals(listOf("x", "y", "w"), picks.ids)
    }

    @Test
    fun `a number past the end is clamped to the last one offered`() {
        val unnumbered = numbering("x", "y")
        unnumbered.place("w", 9)
        assertEquals(listOf("x", "y", "w"), unnumbered.ids)

        val numbered = numbering("x", "y", "z")
        numbered.place("x", 9)
        assertEquals("a numbered row cannot go past the count", listOf("y", "z", "x"), numbered.ids)
    }

    @Test
    fun `a number below 1 is clamped to 1`() {
        val picks = numbering("x", "y")

        picks.place("w", 0)
        assertEquals(listOf("w", "x", "y"), picks.ids)

        picks.place("y", -4)
        assertEquals(listOf("y", "w", "x"), picks.ids)
    }

    @Test
    fun `picking a row's own number changes nothing`() {
        val picks = numbering("x", "y", "z")

        picks.place("y", 2)

        assertEquals(listOf("x", "y", "z"), picks.ids)
    }

    @Test
    fun `a numbered row is offered 1 to the count, an unnumbered row one more`() {
        val picks = numbering("x", "y", "z")

        assertEquals(1..3, picks.choices("y"))
        assertEquals(1..4, picks.choices("w"))
    }

    @Test
    fun `the first choice in an empty numbering is 1 alone`() {
        val picks = numbering()

        assertEquals(1..1, picks.choices("w"))
        picks.place("w", 1)
        assertEquals(1, picks.numberOf("w"))
    }

    @Test
    fun `Dewi's example - W made 2 then Z made 1`() {
        val picks = numbering("x", "y", "z")

        picks.place("w", 2)
        assertEquals(listOf("x", "w", "y", "z"), picks.ids)

        picks.place("z", 1)
        assertEquals(listOf("z", "x", "w", "y"), picks.ids)
        assertEquals(1, picks.numberOf("z"))
        assertEquals(4, picks.numberOf("y"))
    }

    @Test
    fun `a plain tap still works after a chosen number`() {
        val picks = numbering("x", "y")
        picks.place("w", 1)

        picks.toggle("x")
        picks.toggle("v")

        assertEquals(listOf("w", "y", "v"), picks.ids)
    }

    @Test
    fun `choosing a number outside the mode does not start it`() {
        val picks = OrderPicks("this phone", mutableStateOf(null))

        picks.place("w", 1)

        assertFalse(picks.active)
        assertNull(picks.numberOf("w"))
    }
}
