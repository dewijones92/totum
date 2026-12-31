package com.dewijones92.totum.playback.cast.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeKeyTest {
    private val token = "a-token-made-for-this-test"

    @Test
    fun `it is a plain https address and a token, and comes back as it was written`() {
        listOf("https://home.test", "https://home.test:8443", "http://127.0.0.1:1234").forEach { address ->
            val read = HomeKey.read(HomeKey.of(address, token)!!.written())!!
            assertEquals(address to token, read.address to read.token)
            assertEquals("HomeKey", "$read")
        }
    }

    @Test
    fun `an address that is not safe, or more than an address, is refused`() = listOf(
        "http://home.test",
        "http://192.0.2.7",
        "http://127.0.0.1.home.test",
        "https://home.test/",
        "https://home.test/other",
        "https://home.test?x=1",
        "https://home.test#x",
        "https://user@home.test",
        "HTTPS://home.test/..",
        "ftp://home.test",
        "home.test",
        "",
        "https://" + "a".repeat(300) + ".test",
    ).forEach { assertNull(it, HomeKey.of(it, token)) }

    @Test
    fun `what is no token, and what is not understood, is refused`() {
        listOf("", "short", "a token with spaces in it", "a-token-with-a-line\nX-Other: 1", "x".repeat(300))
            .forEach { assertNull(it, HomeKey.of("https://home.test", it)) }
        listOf("", "{}", "nonsense", """{"address":"https://home.test"}""").forEach { assertNull(it, HomeKey.read(it)) }
    }
}
