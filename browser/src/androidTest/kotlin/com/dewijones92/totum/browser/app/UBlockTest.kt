package com.dewijones92.totum.browser.app

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.browser.AdBlockerState
import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.TabId
import com.dewijones92.totum.browser.TabKind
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
        "/one", "/two", "/next", "/new", "/sleeping", "/on-the-way" ->
            FakeWeb.page(path.drop(1), "<h1>Made-up news</h1>")
        "/fails" -> FakeWeb.hangsUp()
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
        browseWithATabFromLastTime()
        val inTheMiddle = onMain { page.tab }
        val sleeping = onMain { browser.shelf.tabs.all.single { it.address?.whole == news.at("/sleeping") }.id }
        val failed = aTabWithAPageThatFailed()
        onMain { browser.shelf.choose(inTheMiddle) }
        uBlock(on = false, goesOn = false)
        assertEquals(AdBlockerState.STARTING, onMain { browser.guard.state })
        news.asked.clear()

        listOf(browser::back, browser::forward, browser::again).forEach(::isRefused)
        assertEquals("waiting", onMain { title })
        mayGo = true
        until("the link was stopped") { page.refused?.whole == news.at("/next") }
        assertEquals(R.string.note_blocker_stopped, onMain { page.note })
        shot("ublock-origin-stopped")
        onMain { browser.again() }

        onMain { browser.shelf.choose(sleeping) }
        open(news.at("/new"))
        onMain {
            val stoppedOnTheWay = checkNotNull(browser.shelf.newTab(TabKind.ORDINARY))
            browser.shelf.load(stoppedOnTheWay.tab, checkNotNull(PageAddress.read(news.at("/on-the-way"))))
        }
        until("the blank page is there") { page.standing.isThere && !page.isLoading }

        onMain { browser.shelf.choose(failed) }
        isRefused(browser::back)
        assertTrue("the failed page stays", onMain { page.trouble != null && page.standing.isThere })
        onMain { browser.again() }
        Thread.sleep(SETTLES_MS)
        assertEquals("what a server was asked", emptyList<String>(), news.paths().filter { it != "/may-go" })

        uBlock(on = true)
        val waited = listOf("/next", "/sleeping", "/new", "/on-the-way", "/fails")
        until("all that waited opens") { news.paths().containsAll(waited) }
    }

    private fun browseWithATabFromLastTime() {
        val kept = app.getSharedPreferences("totum-browser", Context.MODE_PRIVATE)
        val tabs = """[{"address":"${news.at("/one")}","chosen":true},{"address":"${news.at("/sleeping")}"}]"""
        kept.edit(commit = true) { putString("tabs", tabs) }
        onMain { browser.shelf.bringBack() }
        titleIs("one")
        type("/goes-later", title = "waiting")
        type("/two", title = "two")
        onMain { browser.back() }
        titleIs("waiting")
        until("there is a page on both sides") { page.canGoBack && page.canGoForward }
    }

    private fun aTabWithAPageThatFailed(): TabId {
        open(news.at("/one"))
        titleIs("one")
        onMain { browser.shelf.go(page, checkNotNull(PageAddress.read(news.at("/fails")))) }
        until("it cannot be opened") { page.isStuck && page.standing.isThere && !page.isLoading }
        until("there is a step back") { page.canGoBack }
        return onMain { page.tab }
    }

    private fun type(path: String, title: String) {
        assertTrue(onMain { browser.open(news.at(path)) })
        titleIs(title)
    }

    private fun isRefused(way: () -> Unit) {
        onMain {
            page.note = null
            way()
        }
        assertEquals(R.string.note_blocker_stopped, onMain { page.note })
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
        const val SETTLES_MS = 2_000L
    }
}
