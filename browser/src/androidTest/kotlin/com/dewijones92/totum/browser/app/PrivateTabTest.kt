package com.dewijones92.totum.browser.app

import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.TabKind
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.util.UUID

@RunWith(Parameterized::class)
internal class PrivateTabTest(private val withUBlock: Boolean) : BrowserTest(withUBlock) {
    private val ad get() = news.at("/js/flyad.js", FakeWeb.ADS)

    override fun answer(path: String): MockResponse {
        val word = path.substringAfterLast('/')
        return when {
            path.startsWith("/sign-in/") -> FakeWeb.page(
                "page-$word",
                """<h1>Made-up news</h1><input id="name"><script src="$ad"></script><script>
                document.getElementById('name').value = 'typed-$word';
                document.cookie = 'by-script=cookie-$word; path=/; max-age=86400';
                localStorage.setItem('kept', 'kept-$word');
                sessionStorage.setItem('kept', 'kept-$word');
                Notification.requestPermission();
                const open = indexedDB.open('kept-$word');
                open.onupgradeneeded = () => open.result.createObjectStore('kept');
                const stored = new Promise(done => { open.onsuccess = open.onerror = done; });
                const asked = fetch('/me/again-$word');
                const cached = caches.open('kept-$word').then(c => c.put('/kept-$word', new Response('kept-$word')));
                Promise.allSettled([stored, asked, cached]).then(() => { document.title = 'signed in $word'; });
                </script>""",
                "Set-Cookie" to "signed-in=cookie-$word; Path=/; Max-Age=86400",
                "Set-Cookie" to "for-now=cookie-$word; Path=/",
                "Cache-Control" to "max-age=86400",
            )
            path.startsWith("/me/") -> FakeWeb.page("me", "<h1>Made-up news</h1>")
            path.startsWith("/js/") -> FakeWeb.page("", "")
            else -> FakeWeb.nothing()
        }
    }

    @Test
    fun aPrivateTabLeavesNothingOnTheTabletAndAnOrdinaryOneDoes() {
        val secret = signIn(TabKind.PRIVATE)
        shot("a-private-tab-ublock-$withUBlock")
        uBlockSavesItsFilters()
        Thread.sleep(WRITTEN_MS)
        assertEquals("while it is open", emptyList<String>(), filesWith(secret))
        val again = cookieOf(TabKind.PRIVATE)
        assertTrue("it is signed in, and the site was asked ${whatTheSiteSaw()}", again.contains(secret))
        assertFalse("an ordinary tab knows of it", cookieOf(TabKind.ORDINARY).contains(secret))
        onMain { browser.shelf.closeAll(TabKind.PRIVATE) }
        uBlockSavesItsFilters()
        Thread.sleep(WRITTEN_MS)
        assertEquals("after it is closed", emptyList<String>(), filesWith(secret))
        assertFalse("the next private tab knows of it", cookieOf(TabKind.PRIVATE).contains(secret))

        val ordinary = signIn(TabKind.ORDINARY)
        val ordinaryAgain = cookieOf(TabKind.ORDINARY)
        assertTrue("an ordinary tab is signed in ${whatTheSiteSaw()}", ordinaryAgain.contains(ordinary))
        val end = System.nanoTime() + LONGEST_WRITE_NS
        listOf("cookie-$ordinary", "kept-$ordinary").forEach { words ->
            while (filesWith(words).isEmpty() && System.nanoTime() < end) Thread.sleep(WRITTEN_MS / 10)
            assertTrue("the same search finds what an ordinary tab wrote: $words", filesWith(words).isNotEmpty())
        }

        onMain { browser.clearEverything() }
        until("everything is cleared") { browser.clearing == BrowserHome.Clearing.DONE }
        assertEquals("when it says that everything is cleared", emptyList<String>(), filesWith(ordinary))
        onMain { browser.clearing = BrowserHome.Clearing.NOT_ASKED }
        assertFalse("it is signed out", cookieOf(TabKind.ORDINARY).contains(ordinary))
        uBlockSavesItsFilters()
        Thread.sleep(WRITTEN_MS)
        assertEquals("after everything was cleared", emptyList<String>(), filesWith(ordinary))
    }

    @Test
    fun aPageHandedOverWhileEverythingIsClearedOpensAfterwards() {
        onMain {
            browser.clearEverything()
            browser.openInNewTab(checkNotNull(PageAddress.read(news.at("/me/later"))))
        }
        assertEquals(0, onMain { browser.shelf.tabs.all.size })
        until("everything is cleared") { browser.clearing == BrowserHome.Clearing.DONE }
        onMain { browser.clearing = BrowserHome.Clearing.NOT_ASKED }
        titleIs("me")
    }

    @Test
    fun uBlockWorksInAPrivateTabToo() {
        listOf(TabKind.ORDINARY, TabKind.PRIVATE).forEach { kind ->
            news.asked.clear()
            signIn(kind)
            val adverts = news.paths().filter { it.startsWith("/js/flyad") }
            assertEquals("adverts asked for in a tab that is $kind", if (withUBlock) 0 else 1, adverts.size)
        }
    }

    private fun uBlockSavesItsFilters() {
        if (!withUBlock) return
        var saved: Boolean? = null
        onMain { browser.guard.ublock.saveItsFilters { saved = it } }
        until("uBlock Origin answered") { saved != null }
        assertEquals(true, saved)
    }

    private fun signIn(kind: TabKind): String {
        val word = UUID.randomUUID().toString().replace("-", "")
        open(news.at("/sign-in/$word"), kind)
        titleIs("signed in $word")
        return word
    }

    private fun whatTheSiteSaw() = news.asked.joinToString("\n", "\n") { "${it.target} ${it.headers.toMultimap()}" }

    private fun cookieOf(kind: TabKind): String {
        val path = "/me/" + UUID.randomUUID()
        open(news.at(path), kind)
        until("the page was asked for") { news.paths().contains(path) }
        return news.asked.last { it.target == path }.headers["Cookie"].orEmpty()
    }

    companion object {
        private const val WRITTEN_MS = 10_000L
        private const val LONGEST_WRITE_NS = 60_000_000_000L

        @JvmStatic
        @Parameterized.Parameters(name = "with uBlock {0}")
        fun ways() = listOf(true, false)
    }
}
