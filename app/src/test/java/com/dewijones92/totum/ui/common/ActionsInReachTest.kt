package com.dewijones92.totum.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionsInReachTest {

    private var firstItem = 0
    private var firstOffset = 0
    private val header = HeaderScroll("test")
    private val reach = ActionsInReach(header, { firstItem }, { firstOffset }, { LIST })

    private fun scrolledTo(item: Int, offset: Int = 0) {
        firstItem = item
        firstOffset = offset
    }

    private fun above() = reach.above(index = 2, height = ACTIONS)

    private fun slideAway() {
        header.registerOverTheRows(this) { ACTIONS }
        header.scrolled(-1_000f)
        assertEquals(1f, header.hidden, 0f)
    }

    @Test
    fun `they scroll away with the list like any other item`() {
        slideAway()
        scrolledTo(1, offset = 30)
        assertEquals("the item above them is still first", 0, above())
        scrolledTo(2, offset = 40)
        assertEquals(40, above())
        scrolledTo(9)
        assertEquals("all of them", ACTIONS, above())
    }

    @Test
    fun `deep in the list a small scroll up slides them back and scrolling down takes them away`() {
        slideAway()
        scrolledTo(9)
        header.scrolled(ACTIONS / 2f)
        assertEquals(ACTIONS / 2, above())
        header.scrolled(ACTIONS.toFloat())
        assertEquals("whole, at the top of the list", 0, above())
        header.scrolled(-ACTIONS.toFloat())
        assertEquals(ACTIONS, above())
    }

    @Test
    fun `actions that would hide the rows do not come back`() {
        scrolledTo(9)
        val tall = LIST * 3 / 4 + 1
        assertEquals(tall, reach.above(index = 2, height = tall))
        assertFalse(leavesNoRoom(LIST * 3 / 4, LIST))
        assertTrue(leavesNoRoom(tall, LIST))
    }

    @Test
    fun `nothing comes back where headers stay fixed or where the page has none that slide`() {
        assertTrue(reach.comeBack)
        header.fixed = true
        assertFalse(reach.comeBack)
        assertFalse(ActionsInReach(null, { 0 }, { 0 }, { LIST }).comeBack)
        assertFalse(ActionsInReach(HeaderScroll("fixed", startsFixed = true), { 0 }, { 0 }, { LIST }).comeBack)
    }

    private companion object {
        const val LIST = 800
        const val ACTIONS = 100
    }
}
