package com.dewijones92.totum.browser.app

import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal class WhitePageTest : BrowserTest(withUBlock = true) {
    private val answers = CountDownLatch(1)
    private var usualMs: Long? = null
    private val lostSoFar get() = BrowserLog.count(Happened.PAGE_CAME_TO_NOTHING)

    override fun answer(path: String): MockResponse {
        if (path == "/slow") answers.await(PAGE_MS, TimeUnit.MILLISECONDS)
        return FakeWeb.page(path.drop(1), "<h1>Made-up news</h1>")
    }

    @After
    fun letTheServerGo() {
        answers.countDown()
        usualMs?.let { browser.shelf.lost.patienceMs = it }
    }

    private fun askedFor() = news.paths().count { it == "/slow" }

    private fun opensTheSlowOne() {
        open(news.at("/slow"))
        until("the server was asked") { askedFor() == 1 && page.sentOn.mayBeLost }
    }

    private fun theEngineLosesIt(andStops: Boolean) = onMain {
        val session = page.session
        session.navigationDelegate?.onLocationChange(session, PageGoes.NOTHING, emptyList(), false)
        if (andStops) session.progressDelegate?.onPageStop(session, true)
    }

    @Test
    fun aSlowSiteIsLeftToAnswer() {
        val before = lostSoFar
        opensTheSlowOne()
        Thread.sleep(SLOW_SITE_MS)
        assertEquals(before, lostSoFar)
        assertEquals(1, askedFor())
        answers.countDown()
        titleIs("slow")
    }

    @Test
    fun aPageThatTheEngineLosesIsAskedForOnceMoreAndNeverTwice() {
        val before = lostSoFar
        opensTheSlowOne()
        theEngineLosesIt(andStops = true)
        until("it is asked for once more") { askedFor() == 2 && page.lastAsked?.whole == news.at("/slow") }
        assertFalse("never as if it were typed", onMain { page.isTrusted })
        theEngineLosesIt(andStops = true)
        Thread.sleep(SLOW_SITE_MS)
        assertEquals("no loop", before + 1, lostSoFar)
        assertEquals(2, askedFor())
        assertNull("no site hears where it came from", news.asked.last { it.target == "/slow" }.headers["Referer"])
        answers.countDown()
        titleIs("slow")
        assertFalse("⬅️ has no place more", onMain { page.canGoBack })
    }

    @Test
    fun aPageThatIsLostWithoutAWordIsAskedForOnceMoreToo() {
        usualMs = browser.shelf.lost.patienceMs
        browser.shelf.lost.patienceMs = SHORT_MS
        opensTheSlowOne()
        theEngineLosesIt(andStops = false)
        until("it is asked for once more") { askedFor() == 2 }
        answers.countDown()
        titleIs("slow")
    }

    @Test
    fun whoeverWentElsewhereIsNotSentBack() {
        val before = lostSoFar
        opensTheSlowOne()
        theEngineLosesIt(andStops = true)
        onMain { browser.open(news.at("/two")) }
        titleIs("two")
        Thread.sleep(SLOW_SITE_MS)
        assertEquals("two", onMain { title })
        assertEquals(before, lostSoFar)
        assertEquals(1, askedFor())
    }

    private companion object {
        const val SLOW_SITE_MS = 6_000L
        const val SHORT_MS = 2_000L
    }
}
