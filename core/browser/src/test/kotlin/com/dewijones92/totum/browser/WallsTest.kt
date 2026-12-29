package com.dewijones92.totum.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class WallsTest {
    private val news = PageAddress.read("https://news.example/")
    private val router = PageAddress.read("http://192.168.1.1/")
    private val walls = Walls("moz-extension://blocker/")

    private fun judge(to: String, from: PageAddress? = news, byThePerson: Boolean = false): WhyNot? =
        (walls.judge(Asked(to, from, byThePerson)) as? Passage.Refused)?.why

    @Test
    fun `a page may lead to another page`() {
        val fine = listOf(
            "https://other.example/",
            "http://other.example/",
            "about:blank",
            "about:srcdoc",
            "blob:https://news.example/1",
            "moz-extension://blocker/document-blocked.html",
        )
        assertEquals(emptyList<String>(), fine.filter { judge(it) != null })
    }

    @Test
    fun `a page on the internet leads nobody into the home`() {
        val home = listOf("http://192.168.1.1/", "http://nas.local/", "http://localhost:8080/", "http://2130706433/")
        assertEquals(home.associateWith { WhyNot.HOME_NETWORK }, home.associateWith { judge(it) })
        assertEquals(home.associateWith { WhyNot.HOME_NETWORK }, home.associateWith { judge(it, from = null) })
    }

    private fun isLookedUp(to: String, from: PageAddress? = news, byThePerson: Boolean = false, typed: String? = null) =
        walls.mustBeLookedUp(Asked(to, from, byThePerson), PageAddress.read(typed))

    @Test
    fun `a name is looked up unless the person or the home itself asked for it`() {
        assertEquals(true, isLookedUp("http://other.example/"))
        assertEquals(true, isLookedUp("http://other.example/", from = null))
        assertEquals(true, isLookedUp("http://other.example/", typed = "http://news.example/"))
        assertEquals(false, isLookedUp("http://other.example/", byThePerson = true))
        assertEquals(false, isLookedUp("http://other.example/two", typed = "http://other.example/"))
        assertEquals(false, isLookedUp("http://other.example/", from = router))
        assertEquals(false, isLookedUp("about:blank"))
    }

    @Test
    fun `the person may open a home address, and go on from there`() {
        assertEquals(null, judge("http://192.168.1.1/", from = null, byThePerson = true))
        assertEquals(null, judge("http://nas.local/", from = router))
    }

    @Test
    fun `no page opens another app`() {
        val apps = listOf(
            "intent://x#Intent;end",
            "market://details?id=x",
            "tel:123",
            "mailto:a",
            "sms:1",
            "vlc://x",
            "ftp://x/",
        )
        assertEquals(apps.associateWith { WhyNot.ANOTHER_APP }, apps.associateWith { judge(it, byThePerson = true) })
    }

    @Test
    fun `nothing inside the tablet or the engine is a page`() {
        val inside = listOf(
            "file:///data/data/x", "content://x/y", "about:config", "chrome://global", "resource://android/assets/",
            "javascript:alert(1)", "view-source:https://news.example/", "jar:file:///x!/y", "moz-extension://another/x",
            "https://%31%32%37.0.0.1/", "news.example",
        )
        assertEquals(inside.associateWith { WhyNot.NOT_A_PAGE }, inside.associateWith { judge(it, byThePerson = true) })
    }
}
