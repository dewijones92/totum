package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AnsweredListsTest {

    private var marks = 0
    private fun lists(maxRows: Int = 100) = AnsweredLists(maxRows) { "m${++marks}" }

    private fun state(ids: String, revision: Long, device: String = "bar") =
        TargetState(speaker(device), entries = ids.map { TargetEntry(podcastItem("$it")) }, revision = revision)

    private fun AnsweredLists.idsOf(revision: Long, device: String = "bar") =
        rows(device, revision)?.joinToString("") { it.item.itemId }

    @Test
    fun `it remembers each list it noted, and shares the rows that stayed`() {
        val lists = lists()
        lists.noting(state("abc", 5))
        lists.noting(state("abXc", 6))

        assertEquals("abc", lists.idsOf(5))
        assertEquals("abXc", lists.idsOf(6))
        assertSame(lists.rows("bar", 5)!!.last(), lists.rows("bar", 6)!!.last())
        lists.noting(state("abXc", 6))
        assertEquals("the same list noted again is not counted twice", 7, lists.rowsHeld)
    }

    @Test
    fun `over the limit the list used longest ago goes first, whichever device's it is`() {
        val lists = lists(maxRows = 9)
        lists.noting(state("abc", 5))
        lists.noting(state("pqr", 5, device = "tv"))
        lists.noting(state("abd", 6))
        lists.rows("bar", 5)
        lists.noting(state("abe", 7))

        assertNull(lists.rows("tv", 5))
        assertEquals(listOf("abc", "abd", "abe"), listOf(5L, 6L, 7L).map { lists.idsOf(it) })
        assertEquals(9, lists.rowsHeld)
    }

    @Test
    fun `a device keeps eight lists at most, and a list over the limit is not kept at all`() {
        val lists = lists(maxRows = 20)
        (1L..10L).forEach { lists.noting(state("a", it)) }
        lists.noting(state("abcdefghijklmnopqrstuvwxyz", 11))

        assertEquals((3L..10L).toList(), (1L..11L).filter { lists.rows("bar", it) != null })
        assertEquals(8, lists.rowsHeld)
    }

    @Test
    fun `a revision that goes back gets a new mark and forgets the lists of that device only`() {
        val lists = lists()
        val first = lists.noting(state("abc", 50))
        val tv = lists.noting(state("pqr", 50, device = "tv"))

        val second = lists.noting(state("xyz", 40))

        assertNotEquals(first, second)
        assertNull(lists.rows("bar", 50))
        assertEquals("xyz", lists.idsOf(40))
        assertEquals(tv, lists.noting(state("pqr", 50, device = "tv")))
        assertEquals("the mark stays while the numbers go up", second, lists.noting(state("xyzw", 41)))
    }

    @Test
    fun `an older list that is still remembered keeps the mark, and the newer lists stay`() {
        val lists = lists()
        val mark = lists.noting(state("abc", 5))
        lists.noting(state("abXc", 6))

        assertEquals(mark, lists.noting(state("abc", 5)))

        assertEquals("abXc", lists.idsOf(6))
        assertEquals("the newest number is still 6", mark, lists.noting(state("abXcd", 7)))
        assertEquals(12, lists.rowsHeld)
    }

    @Test
    fun `an older number with other rows is a number that means two lists, and gets a new mark`() {
        val lists = lists()
        val mark = lists.noting(state("abc", 5))
        lists.noting(state("abXc", 6))

        assertNotEquals(mark, lists.noting(state("xyz", 5)))

        assertNull(lists.rows("bar", 6))
        assertEquals("xyz", lists.idsOf(5))
    }

    @Test
    fun `each run of the Pi has a mark of its own`() {
        assertNotEquals(AnsweredLists().noting(state("a", 5)), AnsweredLists().noting(state("a", 5)))
    }
}
