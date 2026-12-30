package com.dewijones92.totum.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class AccountMarkTest {

    private val mark = AccountMark("not read")

    @Test
    fun `the newest tap is shown until every tap is answered, then what was taken last`() {
        mark.says("off")
        val first = mark.shows("on")
        val second = mark.shows("off again")

        second(false)
        assertEquals("the first may still be taken", "off again", mark.shown.value)
        first(true)
        assertEquals("on", mark.shown.value)
    }

    @Test
    fun `an answer for an older tap does not undo a newer one that was taken`() {
        val first = mark.shows("on")
        val second = mark.shows("off")

        second(true)
        first(true)

        assertEquals("off", mark.shown.value)
    }

    @Test
    fun `what the account says while a tap waits is where a refused tap goes back to`() {
        val tap = mark.shows("on")
        mark.says("off")
        assertEquals("on", mark.shown.value)

        tap(false)
        assertEquals("off", mark.shown.value)

        mark.shows("on")(true)
        mark.says("off")
        assertEquals("that was asked before the tap was taken", "on", mark.shown.value)
    }

    @Test
    fun `an answer for the video before is not shown on the next one`() {
        val tap = mark.shows("on")
        mark.startAgain()
        mark.says("off")

        tap(true)

        assertEquals("off", mark.shown.value)
    }
}
