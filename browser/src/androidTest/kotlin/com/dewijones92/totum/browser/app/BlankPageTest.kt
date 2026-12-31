package com.dewijones92.totum.browser.app

import android.content.Context
import android.os.SystemClock
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import com.dewijones92.totum.browser.TabKind
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mozilla.geckoview.GeckoSession

@RunWith(Parameterized::class)
internal class BlankPageTest(withUBlock: Boolean) : BrowserTest(withUBlock) {
    override fun answer(path: String): MockResponse = FakeWeb.page(path, "<h1>Made-up news</h1>")

    private fun kept() = app.getSharedPreferences("totum-browser", Context.MODE_PRIVATE).all.values.joinToString()

    private fun whatIsSeen() = browser.shelf.current?.let {
        listOf(it.address?.whole, it.lastAsked?.whole, title, browser.shelf.tabs.current?.address?.whole, kept())
    }.orEmpty().joinToString(" ")

    @Test
    fun nothingIsSeenOfTheBlankPageThatComesFirst() = TabKind.entries.forEach { kind ->
        val blank = checkNotNull(browser.guard.doorstep.place)
        var history = emptyList<String>()
        val remembers = object : GeckoSession.HistoryDelegate {
            override fun onHistoryStateChange(
                session: GeckoSession,
                state: GeckoSession.HistoryDelegate.HistoryList,
            ) {
                history = state.map { place -> place.uri }
            }
        }
        open(news.at("/one"), kind)
        onMain { page.session.historyDelegate = remembers }
        val seen = mutableSetOf<String>()
        until("the page is there") { title.also { seen += whatIsSeen() } == "/one" }
        Thread.sleep(SETTLES_MS)
        seen += onMain(::whatIsSeen)
        assertEquals("seen in a tab that is $kind", emptyList<String>(), seen.filter { blank in it })
        assertEquals("⬅️ on the first page", false, onMain { page.mayGoBack })
        onMain { browser.open(news.at("/two")) }
        titleIs("/two")
        until("the history has both pages") { history.size > 1 && page.mayGoBack }
        assertEquals("the history", listOf("/one", "/two"), history.map { it.substringAfter(news.port.toString()) })
        onMain { browser.back() }
        titleIs("/one")
        until("⬅️ ends at the first page") { !page.mayGoBack }
        onMain { browser.shelf.closeAll(kind) }
    }

    @Test
    fun howMuchLaterTheFirstPageOpens() {
        val before = BrowserLog.count(Happened.DOORSTEP_PASSED_AFTER_MS)
        val times = (1..ROUNDS).map { round ->
            listOf("over the blank page", "straight").associateWith { way ->
                val path = "/$round-${way.first()}"
                val start = SystemClock.elapsedRealtime()
                val end = start + PAGE_MS
                if (way == "straight") onMain { browser.open(news.at(path)) } else open(news.at(path))
                while (onMain { title } != path && SystemClock.elapsedRealtime() < end) Thread.sleep(LOOK_MS)
                (SystemClock.elapsedRealtime() - start).also { onMain { browser.shelf.closeAll(TabKind.ORDINARY) } }
            }
        }
        times.first().keys.forEach { way ->
            println("dewidebug the first page of a new tab $way took ${times.map { it.getValue(way) }.sorted()} ms")
        }
        val passed = BrowserLog.count(Happened.DOORSTEP_PASSED_AFTER_MS) - before
        assertEquals("only what is not typed goes over the blank page, and its time is logged", ROUNDS, passed)
    }

    companion object {
        private const val ROUNDS = 7
        private const val LOOK_MS = 10L
        private const val SETTLES_MS = 1_500L

        @JvmStatic
        @Parameterized.Parameters(name = "with uBlock {0}")
        fun ways() = listOf(true, false)
    }
}
