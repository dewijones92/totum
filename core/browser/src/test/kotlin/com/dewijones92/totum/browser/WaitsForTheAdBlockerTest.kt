package com.dewijones92.totum.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaitsForTheAdBlockerTest {
    private val opened = mutableListOf<Pair<Long, String>>()
    private val gate = WaitsForTheAdBlocker { tab, page -> opened += tab.number to page.host }
    private val news = checkNotNull(PageAddress.read("https://news.example/"))
    private val other = checkNotNull(PageAddress.read("https://other.example/"))

    @Test
    fun `no page opens before the ad blocker is ready, and then each tab opens its newest`() {
        gate.ask(TabId(1), news)
        gate.ask(TabId(1), other)
        gate.ask(TabId(2), news)
        gate.ask(TabId(3), news)
        gate.forget(TabId(3))
        assertEquals(2, gate.waits)
        assertTrue(opened.isEmpty())
        gate.now(AdBlockerState.READY)
        assertEquals(listOf(1L to "other.example", 2L to "news.example"), opened)
        gate.ask(TabId(4), news)
        assertEquals(4L to "news.example", opened.last())
    }

    @Test
    fun `when it fails the pages wait until the person says go on without it`() {
        gate.ask(TabId(1), news)
        gate.now(AdBlockerState.FAILED)
        assertTrue(opened.isEmpty())
        gate.goOnWithout()
        assertEquals(1, opened.size)
        assertEquals(0, gate.waits)
        assertTrue(gate.goesOnWithout)
    }
}
