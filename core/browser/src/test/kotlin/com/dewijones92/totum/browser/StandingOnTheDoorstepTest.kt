package com.dewijones92.totum.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StandingOnTheDoorstepTest {
    private fun page(name: String) = checkNotNull(PageAddress.read("https://$name.example/"))

    private val standing = StandingOnTheDoorstep()

    private fun opens(name: String): Int = standing.numberFor(page(name)).also(standing::arrivesAt)

    @Test
    fun `the place it was sent to is no step back, and one it left before is`() {
        val first = opens("one")
        assertEquals(page("one"), standing.standsFor)
        assertFalse(standing.isBack)
        standing.leaves(forAPage = true)
        assertNull(standing.standsFor)
        standing.arrivesAt(first)
        assertEquals(page("one"), standing.standsFor)
        assertTrue(standing.isBack)
        assertFalse("another page", standing.takesUp(page("two")))
        assertTrue(standing.takesUp(page("one")))
        assertFalse("it is taken up once", standing.isBack || standing.takesUp(page("one")))
    }

    @Test
    fun `told twice that it is there, it takes nothing up again`() {
        val first = opens("one")
        standing.leaves(forAPage = true)
        standing.arrivesAt(first)
        standing.takesUp(page("one"))
        standing.arrivesAt(first)
        assertFalse(standing.isBack)
    }

    @Test
    fun `each number stands for its own page, also from one step to the next`() {
        val numbers = listOf("one", "two").map(::opens)
        assertEquals(2, numbers.toSet().size)
        standing.arrivesAt(numbers.first())
        assertTrue(standing.isBack)
        assertEquals(page("one"), standing.standsFor)
    }

    @Test
    fun `it keeps its place in the history until a page opens there`() {
        opens("one")
        standing.leaves(forAPage = false)
        assertFalse(standing.isThere)
        assertFalse("only a step back is taken up", standing.takesUp(page("one")))
        assertEquals(listOf(true, false), listOf("one", "two").map { standing.hasAPlaceFor(page(it)) })
        standing.leaves(forAPage = true)
        assertFalse(standing.hasAPlaceFor(page("one")))
    }

    @Test
    fun `it waits only for the number it gave out last, and no longer when the person goes elsewhere`() {
        val first = opens("one")
        val second = standing.numberFor(page("two"))
        assertEquals(listOf(false, true, false, false), listOf(first, second, 99, null).map(standing::waitsFor))
        standing.goesElsewhere()
        assertFalse(standing.waitsFor(second))
    }

    @Test
    fun `a number that this tab did not give out stands for nothing`() {
        opens("one")
        listOf(0, -1, 2, 99).forEach {
            standing.arrivesAt(it)
            assertTrue(standing.isThere)
            assertNull(standing.standsFor)
        }
        assertNull(StandingOnTheDoorstep().apply { arrivesAt(1) }.standsFor)
    }

    @Test
    fun `written into a log by mistake it says nothing of a page`() {
        opens("secret")
        assertFalse(standing.toString().contains("secret"))
    }
}
