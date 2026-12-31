package com.dewijones92.totum.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class TypedTest {
    private fun outcome(typed: String): String = when (val it = Typed.understand(typed)) {
        Typed.Empty -> "empty"
        Typed.NotForABrowser -> "no"
        is Typed.Page -> it.address.whole
        is Typed.Search -> "search " + it.address.whole.substringAfter("?q=")
    }

    @Test
    fun `an address opens and everything else is searched for`() {
        val expected = mapOf(
            "news.example" to "https://news.example",
            "  news.example/a b".trim().replace(" ", "-") to "https://news.example/a-b",
            "https://news.example/x" to "https://news.example/x",
            "news.example:8443/x" to "https://news.example:8443/x",
            "192.168.1.1" to "http://192.168.1.1",
            "localhost:8080" to "http://localhost:8080",
            "nas:5000" to "http://nas:5000",
            "nas.local" to "http://nas.local",
            "[::1]" to "http://[::1]",
            "red pandas" to "search red+pandas",
            "pandas" to "search pandas",
            "3.5" to "search 3.5",
            "what is 1.2.3?" to "search what+is+1.2.3%3F",
            "recipe: soup" to "search recipe%3A+soup",
            "a&b=c" to "search a%26b%3Dc",
            "   " to "empty",
        )
        assertEquals(expected, expected.mapValues { (typed, _) -> outcome(typed) })
    }

    @Test
    fun `an address of the inside of an app or the tablet is not opened and not sent to a search page`() {
        val typed = listOf(
            "javascript:alert(1)", "file:///sdcard/x", "about:config", "content://x/y", "intent://x#Intent;end",
            "data:text/html,x", "view-source:https://news.example", "chrome://global", "moz-extension://x/y",
        )
        assertEquals(typed.associateWith { "no" }, typed.associateWith(::outcome))
    }
}
