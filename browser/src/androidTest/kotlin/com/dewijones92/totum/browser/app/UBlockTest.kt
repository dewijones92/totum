package com.dewijones92.totum.browser.app

import com.dewijones92.totum.browser.AdBlockerState
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal class UBlockTest : BrowserTest(withUBlock = true) {
    @Volatile private var mayGo = false

    override fun answer(path: String): MockResponse = when (path) {
        "/goes-later" -> FakeWeb.page(
            "waiting",
            """<h1>Made-up news</h1><script>
            const goes = async () => {
                if ((await fetch('/may-go')).ok) location.href = '/next'; else setTimeout(goes, 300);
            };
            goes();
            </script>""",
        )
        "/may-go" -> if (mayGo) FakeWeb.page("", "") else FakeWeb.nothing()
        "/next" -> FakeWeb.page("next", "<h1>Made-up news</h1>")
        "/advert" -> FakeWeb.page(
            "",
            """<h1>Made-up news</h1><script src="${news.at("/js/flyad.js", FakeWeb.ADS)}"></script>
            <script>document.title = 'read';</script>""",
        )
        else -> FakeWeb.nothing()
    }

    @Test
    fun itsSettingsStayOnTheScreen() {
        onMain { browser.guard.ublock.openSettings() }
        until("the settings are there") { page.hasPage && !page.isLoading && title.isNotBlank() }
        assertFalse(onMain { page.isEmpty })
        shot("the-settings-of-ublock-origin")
    }

    @Test
    fun nothingOpensWhenItHasStopped() {
        open(news.at("/goes-later"))
        titleIs("waiting")
        uBlock(on = false, goesOn = false)
        assertEquals(AdBlockerState.STARTING, onMain { browser.guard.state })
        mayGo = true
        until("the page was stopped") { page.refused?.whole == news.at("/next") }
        val stopped = R.string.note_blocker_stopped
        assertEquals(stopped, onMain { page.note })
        listOf(browser::back, browser::forward).forEach { way ->
            onMain {
                page.note = null
                way()
            }
            assertEquals(stopped, onMain { page.note })
        }
        shot("ublock-origin-stopped")
        assertEquals("waiting", onMain { title })
        assertFalse(news.paths().contains("/next"))
        uBlock(on = true)
        onMain { browser.again() }
        titleIs("next")
    }

    @Test
    fun itStartsAgainFromTheFiltersItSavedAndStillBlocks() {
        whileUBlockKeepsItsFilters { Thread.sleep(BETWEEN_LISTS_MS) }
        uBlock(on = false, goesOn = false)
        uBlock(on = true)
        assertTrue(onMain { browser.guard.ublock.startedFromItsImage })
        open(news.at("/advert"))
        titleIs("read")
        assertEquals(listOf("/advert"), news.paths().filter { it == "/advert" || "flyad" in it })
    }

    @Test
    fun itMayCloseATabThatItDoesNotWant() {
        open(news.at("/next"))
        titleIs("next")
        onMain { browser.guard.ublock.closesTabs.onCloseTab(null, page.session) }
        until("the tab is closed") { browser.shelf.tabs.all.isEmpty() }
    }

    private companion object {
        const val BETWEEN_LISTS_MS = 3_000L
    }
}
