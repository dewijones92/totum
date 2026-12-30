package com.dewijones92.totum.browser.app

import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.TabKind
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebRequestError

@RunWith(Parameterized::class)
internal class BackAndForwardTest(withUBlock: Boolean) : BrowserTest(withUBlock) {
    @Volatile private var isThere = false

    @Volatile private var mayClose = false
    private var history = emptyList<String>()
    private lateinit var loads: Loads
    private val blank get() = browser.guard.doorstep.address

    override fun answer(path: String): MockResponse = when (path.substringBefore('?')) {
        "/later" -> if (isThere) says("later") else FakeWeb.hangsUp()
        "/may-close" -> if (mayClose) says("yes") else FakeWeb.nothing()
        "/goes" -> page("location.href = there;")
        "/replaces" -> page("location.replace(there);")
        "/opens" -> page("window.open(there);")
        "/frames" -> page("document.body.append(Object.assign(document.createElement('iframe'), { src: there }));")
        "/sends" -> FakeWeb.goesTo(blank + path.substringAfter('?'))
        "/opens-a-window" -> page("window.open('/closes-itself');")
        "/closes-itself" -> page(
            """const looks = async () => {
                if ((await fetch('/may-close')).ok) window.close(); else setTimeout(looks, 300);
            };
            looks();""",
        )
        else -> says(path.substringBefore('?').drop(1))
    }

    private fun says(title: String) = FakeWeb.page(title, "<h1>Made-up news</h1>")

    private fun page(script: String) = FakeWeb.page(
        "ready",
        "<h1>Made-up news</h1><script>const there = '$blank' + location.search.slice(1); $script</script>",
    )

    private fun type(path: String) = assertTrue(onMain { browser.open(news.at(path)) })

    private fun typeAndSee(path: String) {
        type("/$path")
        titleIs(path)
    }

    private fun share(address: String) = onMain {
        browser.shelf.go(page, checkNotNull(PageAddress.read(address)))
    }

    private fun failsToOpen(address: String) = until("it cannot be opened: $address") {
        page.trouble != null && page.lastAsked?.whole == address && loads.areOver
    }

    private fun placesOf(uris: List<String>) = uris.map { it.substringAfter(news.port.toString()) }

    private fun startsWithOne() {
        open(news.at("/one"))
        titleIs("one")
        val remembers = object : GeckoSession.HistoryDelegate {
            override fun onHistoryStateChange(
                session: GeckoSession,
                state: GeckoSession.HistoryDelegate.HistoryList,
            ) {
                history = state.map { it.uri }
            }
        }
        onMain {
            page.session.historyDelegate = remembers
            loads = Loads(checkNotNull(page.session.progressDelegate))
            page.session.progressDelegate = loads
        }
    }

    @Test
    fun aWindowThatClosesItselfLeadsBackToThePageItCameFrom() {
        val front = listOf("/one", "/two", "/three").map { path ->
            open(news.at(path))
            titleIs(path.drop(1))
            onMain { page.tab }
        }.first()
        onMain { browser.shelf.choose(front) }
        type("/opens-a-window")
        until("the window is there") { browser.shelf.tabs.all.size == 4 && page.tab != front }
        mayClose = true
        until("the window is gone") { browser.shelf.tabs.all.size == 3 }
        assertEquals(front, onMain { page.tab })
        assertEquals("ready", onMain { title })
    }

    @Test
    fun afterGoingBackAgainMeansThePageThatIsShown() {
        startsWithOne()
        typeAndSee("two")
        onMain {
            page.refuse(checkNotNull(PageAddress.read(news.at("/left"))))
            browser.back()
        }
        titleIs("one")
        until("⬅️ is over") { page.lastAsked?.whole == news.at("/one") }
        news.asked.clear()
        onMain { browser.again() }
        until("it is loaded again") { "/one" in news.paths() }
        assertFalse("/left" in news.paths())
        onMain {
            browser.forward()
            val error = WebRequestError(WebRequestError.ERROR_NET_RESET, WebRequestError.ERROR_CATEGORY_NETWORK)
            page.session.navigationDelegate?.onLoadError(page.session, news.at("/two"), error)
            assertEquals("a step that failed", news.at("/two"), page.lastAsked?.whole)
        }
    }

    @Test
    fun aPageThatFailedIsTriedAgainByBackAndIsNoTrap() {
        startsWithOne()
        val later = news.at("/later")
        share(later)
        failsToOpen(later)
        onMain { browser.again() }
        failsToOpen(later)
        typeAndSee("two")
        val failedBefore = BrowserLog.count(Happened.PAGE_FAILED)
        onMain { browser.back() }
        failsToOpen(later)
        Thread.sleep(SETTLES_MS)
        assertEquals("it is tried once", failedBefore + 1, BrowserLog.count(Happened.PAGE_FAILED))
        assertEquals(later, onMain { browser.shelf.tabs.current?.address?.whole })
        assertEquals("no place is added by asking again before", 3, history.size)
        onMain { browser.again() }
        failsToOpen(later)
        Thread.sleep(SETTLES_MS)
        assertEquals("nor by asking again now", 3, history.size)
        assertTrue(onMain { page.mayGoBack })
        onMain { browser.back() }
        titleIs("one")
        until("⬅️ ends at the first page") { !page.mayGoBack && page.trouble == null }
        assertEquals("nor by any step", 3, history.size)
    }

    @Test
    fun aPageThatFailedIsTriedAgainByForward() {
        startsWithOne()
        val later = news.at("/later")
        share(later)
        failsToOpen(later)
        onMain { browser.back() }
        titleIs("one")
        until("➡️ is there") { page.canGoForward && page.trouble == null }
        onMain { browser.forward() }
        failsToOpen(later)
        assertEquals("no place is added", 2, history.size)
        onMain { browser.back() }
        titleIs("one")
        until("➡️ is there again") { page.canGoForward && page.trouble == null }
        isThere = true
        onMain { browser.forward() }
        titleIs("later")
        until("the history is told") { placesOf(history) == listOf("/one", "/later") }
    }

    @Test
    fun aPageThatFailedTakesTheBlankPagesPlaceOnceItAnswers() {
        startsWithOne()
        val later = news.at("/later")
        share(later)
        failsToOpen(later)
        typeAndSee("two")
        onMain { page.typed = PageAddress.read(later) }
        isThere = true
        onMain { browser.back() }
        titleIs("later")
        until("the history is told") { placesOf(history) == listOf("/one", "/later", "/two") }
        assertFalse("it counts as from outside", onMain { page.isTrusted })
        assertNull("where it came from", news.asked.last { it.target == "/later" }.headers["Referer"])
        onMain { browser.back() }
        titleIs("one")
    }

    @Test
    fun aStepBackLeadsNobodyIntoTheHome() {
        startsWithOne()
        val hidden = home.at("/", FakeWeb.HIDDEN_HOME)
        share(hidden)
        until("it was stopped") { page.trouble == Trouble.HOME }
        typeAndSee("two")
        onMain { page.typed = PageAddress.read(hidden) }
        onMain { browser.back() }
        until("it was stopped again") { page.trouble == Trouble.HOME }
        Thread.sleep(SETTLES_MS)
        assertEquals(emptyList<String>(), home.paths())
        onMain { browser.back() }
        titleIs("one")
    }

    @Test
    fun noPageCanSendATabToWhatABlankPageStoodFor() {
        startsWithOne()
        share(news.at("/later"))
        failsToOpen(news.at("/later"))
        isThere = true
        val ways = listOf("goes", "replaces", "opens", "frames", "sends").flatMap { way ->
            listOf(news.at("/$way"), news.at("/$way", "127.0.0.1")).flatMap { listOf("$it?1", "$it?99") }
        }
        (ways + listOf(blank + "1", blank + "99")).forEach { way ->
            news.asked.clear()
            onMain { browser.open(way) }
            until("it was asked for: $way") { way.startsWith(blank) || news.asked.isNotEmpty() }
            Thread.sleep(SETTLES_MS)
            assertFalse("the page was opened by $way", "/later" in news.paths())
            assertEquals("a window was opened by $way", 1, onMain { browser.shelf.tabs.all.size })
            assertFalse("the blank page is shown by $way", onMain { page.address?.whole.orEmpty().startsWith(blank) })
        }
    }

    @Test
    fun aNumberThatThisTabDidNotGiveOutIsTheStartPage() {
        startsWithOne()
        listOf(1, 99).forEach { number ->
            onMain {
                val fresh = checkNotNull(browser.shelf.newTab(TabKind.ORDINARY))
                val session = fresh.session
                session.navigationDelegate?.onLocationChange(session, "$blank$number", emptyList(), false)
                session.progressDelegate?.onPageStop(session, true)
                assertTrue("the start page", fresh.isEmpty)
                assertNull(fresh.trouble)
            }
        }
        Thread.sleep(SETTLES_MS)
        assertEquals(listOf("/one"), news.paths().filter { it == "/one" })
        onMain { TabKind.entries.forEach(browser.shelf::closeAll) }
        assertEquals("what is remembered goes with its tab", 0, onMain { browser.shelf.awake.size })
    }

    private class Loads(private val shows: GeckoSession.ProgressDelegate) : GeckoSession.ProgressDelegate {
        var areOver = false
            private set

        override fun onPageStart(session: GeckoSession, url: String) {
            areOver = false
            shows.onPageStart(session, url)
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            shows.onPageStop(session, success)
            areOver = true
        }

        override fun onProgressChange(session: GeckoSession, progress: Int) = shows.onProgressChange(session, progress)

        override fun onSecurityChange(
            session: GeckoSession,
            securityInfo: GeckoSession.ProgressDelegate.SecurityInformation,
        ) = shows.onSecurityChange(session, securityInfo)
    }

    companion object {
        private const val SETTLES_MS = 1_500L

        @JvmStatic
        @Parameterized.Parameters(name = "with uBlock {0}, {index}")
        fun ways() = List(5) { listOf(true, false) }.flatten()
    }
}
