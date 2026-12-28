package com.dewijones92.totum.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeAddressTest {

    @Test
    fun `the page may be typed in any usual way`() {
        val ways = listOf(
            "songs.example/sing",
            " https://songs.example/sing/ ",
            "https://songs.example/sing/index.html",
            "https://songs.example/sing/?song=1#top",
        )
        ways.forEach { assertEquals(it, "https://songs.example/sing/", KaraokeAddress.parse(it)?.value) }
        assertEquals("http://127.0.0.1:8080/", KaraokeAddress.parse("http://127.0.0.1:8080")?.value)
    }

    @Test
    fun `what is no address is none`() {
        listOf("", "   ", "ftp://songs.example/", "two words").forEach { assertNull(it, KaraokeAddress.parse(it)) }
    }

    @Test
    fun `the address and its host are what a report must not hold`() {
        assertEquals(
            listOf("songs.example/sing", "songs.example"),
            KaraokeAddress.secretsIn("https://songs.example/sing/"),
        )
        assertTrue("what calls a host writes it small", "songs.example" in KaraokeAddress.secretsIn("Songs.Example"))
        assertEquals(emptyList<String>(), KaraokeAddress.secretsIn(""))
        assertEquals(listOf("two words"), KaraokeAddress.secretsIn("two words"))
    }
}
