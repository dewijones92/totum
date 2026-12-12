package com.dewijones92.totum.common

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BusyLaneTest {

    @Before fun setUp() = Busy.reset()

    @Test
    fun `background work does not light the busy bar, and is still named for diagnostics`() = runTest {
        withContext(PoliteGate.background()) {
            val handle = Busy.begin("www.youtube.com/feeds/videos.xml")

            assertTrue("the bar was lit by background work", Busy.work.value.isEmpty())
            assertEquals(listOf("www.youtube.com/feeds/videos.xml"), Busy.backgroundWork.value)
            handle.close()
        }

        assertTrue(Busy.backgroundWork.value.isEmpty())
    }

    @Test
    fun `work on any other lane still lights the bar`() = runTest {
        val normal = Busy.begin("a page")
        withContext(PoliteGate.interactive()) { Busy.during("a tap") { assertEquals(2, Busy.work.value.size) } }

        assertEquals(listOf("a page"), Busy.work.value)
        normal.close()
        assertTrue(Busy.backgroundWork.value.isEmpty())
    }

    @Test
    fun `a background handle closed on another lane is still released from the background list`() = runTest {
        val handle = withContext(PoliteGate.background()) { Busy.begin("feed") }

        handle.close()

        assertTrue(Busy.backgroundWork.value.isEmpty())
        assertTrue(Busy.work.value.isEmpty())
    }
}
