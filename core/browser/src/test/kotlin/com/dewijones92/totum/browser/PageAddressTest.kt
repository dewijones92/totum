package com.dewijones92.totum.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageAddressTest {
    @Test
    fun `the host is the one the browser goes to`() {
        val hosts = mapOf(
            "https://www.News.example/a?b#c" to "www.news.example",
            "http://news.example:8080/" to "news.example",
            "https://bank.example@evil.example/" to "evil.example",
            "https://a:b@evil.example:99" to "evil.example",
            "https://evil.example\\@bank.example/" to "evil.example",
            "http://[::1]:80/x" to "[::1]",
            "HTTPS://news.example" to "news.example",
        )
        assertEquals(hosts, hosts.mapValues { (address, _) -> PageAddress.read(address)?.host })
    }

    @Test
    fun `what is not a page is not read as one`() {
        val not = listOf(
            null, "", "news.example", "ftp://news.example", "https:news.example", "https://", "http:///x",
            "https://a b/",
            "https://%31%32%37.0.0.1/", "https://news.example:80x/", "https://news.example/\u0000", "file:///sdcard/a",
            "javascript:alert(1)", "https://news.example/" + "a".repeat(40_000),
        )
        assertEquals(emptyList<String?>(), not.filter { PageAddress.read(it) != null })
    }

    @Test
    fun `it says whether it is encrypted, and which site it is`() {
        val safe = checkNotNull(PageAddress.read("https://www.news.example/x"))
        assertTrue(safe.isEncrypted)
        assertEquals("news.example", safe.site)
        assertFalse(checkNotNull(PageAddress.read("http://news.example")).isEncrypted)
        assertNull(PageAddress.schemeOf("news"))
    }

    @Test
    fun `an address written into a log by mistake says nothing`() {
        assertEquals("an address", PageAddress.read("https://news.example/secret").toString())
    }
}
