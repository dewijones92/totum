package com.dewijones92.totum.browser

import com.dewijones92.totum.common.Breadcrumbs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserLogTest {
    @Test
    fun `a line has what happened and how often, and nothing else`() {
        val before = BrowserLog.count(Happened.WALL_HOME_NETWORK)
        BrowserLog.happened(WhyNot.HOME_NETWORK.happened)
        BrowserLog.happened(Happened.ENGINE_IS_OLD, 31)
        assertEquals(before + 1, BrowserLog.count(Happened.WALL_HOME_NETWORK))
        val lines = Breadcrumbs.snapshot().filter { it.tag == "browser" }.map { it.message }
        assertTrue(lines.any { it == "dewidebug wall home network [times=${before + 1}]" })
        assertTrue(lines.any { it.startsWith("dewidebug engine is old") && it.endsWith("number=31]") })
        assertEquals(Happened.WALL_ANOTHER_APP, WhyNot.ANOTHER_APP.happened)
        assertEquals(Happened.WALL_NOT_A_PAGE, WhyNot.NOT_A_PAGE.happened)
    }

    @Test
    fun `nothing a page may ask for that watches or finds the person is allowed`() {
        val watched =
            listOf(PageWish.CAMERA, PageWish.MICROPHONE, PageWish.PLACE, PageWish.HOME_NETWORK, PageWish.THIS_DEVICE)
        assertTrue(watched.all { it.answer == WishAnswer.REFUSE_AND_SAY })
        assertEquals(listOf(PageWish.SILENT_FILM_BY_ITSELF), PageWish.entries.filter { it.answer == WishAnswer.ALLOW })
    }
}
