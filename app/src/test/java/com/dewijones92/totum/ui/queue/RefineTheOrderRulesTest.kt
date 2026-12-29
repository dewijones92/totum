package com.dewijones92.totum.ui.queue

import com.dewijones92.totum.common.Breadcrumbs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** ADR 233: the numbers outlive the page of their queue, and the Refine page changes them and nothing else. */
class RefineTheOrderRulesTest {
    private val queues = OrderPicksOfQueues()
    private val picks = queues.on("this phone")

    @Before
    fun forgetTheTrail() = Breadcrumbs.clear()

    private fun numbered(vararg ids: String) = picks.apply { begin(ids.toList(), "test") }

    private fun trail() = Breadcrumbs.snapshot().filter { it.tag == "queue" }.map { it.message }

    @Test
    fun `each queue has one set of numbers, and asking again gives the same one`() {
        numbered("a", "b")

        assertSame(picks, queues.on("this phone"))
        assertEquals(listOf("a", "b"), queues.on("this phone").ids)
        assertNotSame(picks, queues.on("speaker"))
        assertFalse(queues.on("speaker").active)
    }

    @Test
    fun `a dragged row takes the number of the row it is over, whichever way it goes`() {
        numbered("a", "b", "c", "d", "e")

        listOf(4, 3, 2, 1).forEach { picks.place("e", it, dragging = true) }
        assertEquals(listOf("e", "a", "b", "c", "d"), picks.ids)

        picks.place("e", 3, dragging = true)
        assertEquals(listOf("a", "b", "e", "c", "d"), picks.ids)
    }

    @Test
    fun `a drag is logged once, when it is dropped, with where it came from and where it went`() {
        numbered("a", "b", "c", "d", "e")
        Breadcrumbs.clear()

        listOf(4, 3, 2, 1).forEach { picks.place("e", it, dragging = true) }
        picks.dropped("e", from = 5)

        assertEquals(1, trail().size)
        assertTrue("${trail()}", "e dragged from number 5 to 1" in trail().single())
    }

    @Test
    fun `closing Refine keeps the numbers in their new order`() {
        numbered("a", "b", "c").refine()
        picks.place("c", 1)

        picks.closeRefine("back")

        assertFalse(picks.refining)
        assertTrue(picks.active)
        assertEquals(listOf("c", "a", "b"), picks.ids)
    }

    @Test
    fun `Done and Cancel close Refine too, and it stays closed when rows are numbered again`() {
        numbered("a", "b").refine()
        assertEquals(listOf("a", "b"), picks.finish())
        assertFalse(picks.refining)

        numbered("a", "b").refine()
        picks.cancel("test")
        numbered("c", "d")
        assertFalse(picks.refining)
    }

    @Test
    fun `numbers can be taken away until none is left, and Refine stays open`() {
        numbered("a", "b").refine()

        picks.toggle("a")
        picks.toggle("b")

        assertTrue(picks.active)
        assertTrue(picks.refining)
        assertEquals(emptyList<String>(), picks.ids)
    }

    @Test
    fun `a queue with nothing left ends the numbering, and Refine with it`() {
        numbered("a", "b").refine()

        picks.retainOnly(emptySet())

        assertFalse(picks.active)
        assertFalse(picks.refining)
        assertTrue("${trail()}", trail().any { "cancelled (the queue has nothing left)" in it })
    }

    @Test
    fun `a page that opens over the app closes Refine on whichever queue it is`() {
        val speaker = queues.on("speaker").apply { begin(listOf("x", "y"), "test") }
        speaker.refine()

        queues.closeRefine("shared page asked for")

        assertFalse(speaker.refining)
        assertEquals(listOf("x", "y"), speaker.ids)
    }
}
