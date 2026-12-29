package com.dewijones92.totum.browser.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.edit
import androidx.test.core.app.ActivityScenario
import com.dewijones92.totum.browser.TabKind
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mozilla.geckoview.GeckoResult
import java.net.InetAddress
import java.net.UnknownHostException

@RunWith(Parameterized::class)
internal class NewTabWallsTest(withUBlock: Boolean) : BrowserTest(withUBlock) {
    private val stopped = setOf(R.string.note_home, R.string.note_this_device)
    private val waysIn get() = listOf(home.at("/", FakeWeb.HIDDEN_HOME), news.at("/sends-by-name"))

    override fun answer(path: String): MockResponse = when (path.substringBefore('?')) {
        "/quiet" -> FakeWeb.page("quiet", "<h1>Made-up news</h1>")
        "/typed" -> FakeWeb.page("typed", "<h1>Made-up news</h1>")
        "/opens" -> FakeWeb.page(
            "opening",
            """<h1>Made-up news</h1><script>
            const [how, address] = decodeURIComponent(location.search.slice(1)).split('&');
            window.open(address, '_blank', how);
            </script>""",
        )
        "/sends-by-name" -> FakeWeb.goesTo(home.at("/sent", FakeWeb.HIDDEN_HOME))
        else -> FakeWeb.nothing()
    }

    private fun wasStopped() = page.note in stopped || page.trouble == Trouble.HOME

    private fun leadsNobodyHome(way: String) {
        val end = SystemClock.uptimeMillis() + PAGE_MS
        while (home.paths().isEmpty() && !onMain(::wasStopped) && SystemClock.uptimeMillis() < end) {
            Thread.sleep(LOOK_MS)
        }
        Thread.sleep(SETTLES_MS)
        println("dewidebug home server was asked ${home.paths()} by $way")
        assertEquals("asked of the home by $way", emptyList<String>(), home.paths())
        assertEquals("what is said about $way", Trouble.HOME, onMain { page.trouble })
        onMain { browser.again() }
        Thread.sleep(SETTLES_MS)
        assertEquals("asked of the home by 🔄 after $way", emptyList<String>(), home.paths())
        onMain { TabKind.entries.forEach(browser.shelf::closeAll) }
    }

    @Test
    fun anotherAppLeadsNobodyIntoTheHomeByAName() = waysIn.forEach { address ->
        val ways = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse(address)),
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, address),
        )
        ways.forEach { asks ->
            screen.close()
            screen = ActivityScenario.launch(asks.setClass(app, BrowserActivity::class.java))
            until("the tab is there") { browser.shelf.current?.lastAsked != null }
            leadsNobodyHome("${asks.action} of $address")
        }
    }

    @Test
    fun aTabFromLastTimeLeadsNobodyIntoTheHomeByAName() = waysIn.forEach { address ->
        val kept = app.getSharedPreferences("totum-browser", Context.MODE_PRIVATE)
        kept.edit(commit = true) { putString("tabs", """[{"address":"$address","chosen":true}]""") }
        onMain { browser.shelf.bringBack() }
        leadsNobodyHome("a tab from last time with $address")
    }

    @Test
    fun aNewWindowLeadsNobodyIntoTheHomeByAName() = listOf("noopener", "").forEach { how ->
        TabKind.entries.forEach { kind ->
            waysIn.forEach { address ->
                open(news.at("/opens?$how&$address"), kind)
                until("the window is there") { browser.shelf.tabs.all.size == 2 && page.lastAsked != null }
                leadsNobodyHome("a window '$how' of a tab that is $kind with $address")
            }
        }
    }

    @Test
    fun aNewWindowOpensAPageOnTheInternet() = listOf("noopener", "").forEach { how ->
        open(news.at("/opens?$how&" + news.at("/quiet", FakeWeb.ADS)))
        titleIs("quiet")
        assertEquals(FakeWeb.ADS, onMain { page.address?.host })
        onMain { TabKind.entries.forEach(browser.shelf::closeAll) }
    }

    @Test
    fun aNewWindowOpensNothingWhenItsNameHasNoAnswerAndOpensItWhenAskedAgain() {
        val silent = listOf<() -> GeckoResult<Array<InetAddress>>>(
            { GeckoResult.fromException(UnknownHostException()) },
            { GeckoResult.fromValue(emptyArray()) },
        )
        silent.forEach { says ->
            onMain { browser.guard.looksUp = { says() } }
            news.asked.clear()
            open(news.at("/opens?noopener&" + news.at("/quiet", FakeWeb.ADS)))
            until("it is said") { browser.shelf.tabs.all.size == 2 && page.trouble == Trouble.NOT_FOUND }
            Thread.sleep(SETTLES_MS)
            assertEquals(Trouble.NOT_FOUND, onMain { page.trouble })
            assertEquals(false, "/quiet" in news.paths())
            onMain { browser.again() }
            titleIs("quiet")
            onMain { TabKind.entries.forEach(browser.shelf::closeAll) }
        }
    }

    @Test
    fun aLateAnswerDoesNotReplaceWhatThePersonOpenedMeanwhile() {
        val late = onMain { GeckoResult<Array<InetAddress>>() }
        onMain { browser.guard.looksUp = { late } }
        open(news.at("/opens?noopener&" + news.at("/quiet", FakeWeb.ADS)))
        until("the window waits") { browser.shelf.tabs.all.size == 2 && page.lastAsked != null }
        assertEquals(true, onMain { browser.open(news.at("/typed")) })
        titleIs("typed")
        onMain { late.complete(FakeWeb.onTheInternet()) }
        Thread.sleep(SETTLES_MS)
        assertEquals("typed", onMain { title })
        assertEquals(false, "/quiet" in news.paths())
    }

    @Test
    fun nothingIsSeenOfTheBlankPageThatComesFirst() {
        open(news.at("/quiet"))
        titleIs("quiet")
        assertEquals("/quiet", onMain { page.address?.whole }?.substringAfter(news.port.toString()))
        assertEquals("there is nothing to go back to", false, onMain { page.mayGoBack })
    }

    companion object {
        private const val SETTLES_MS = 1_500L
        private const val LOOK_MS = 200L

        @JvmStatic
        @Parameterized.Parameters(name = "with uBlock {0}")
        fun ways() = listOf(true, false)
    }
}
