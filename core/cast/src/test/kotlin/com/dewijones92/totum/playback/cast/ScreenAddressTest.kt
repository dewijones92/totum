package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenAddressTest {

    private val key = "k3ynotguessable9"

    @Test
    fun `on the home Wi-Fi the page is at the phone's own address, as before`() {
        assertEquals(
            "http://192.168.0.85:8765/screen#key=$key",
            ScreenAddress.pageUrl("http://192.168.0.85:8765", key),
        )
    }

    @Test
    fun `through the home server's relay the page sits under a session path the home server passes without a token`() {
        val url = ScreenAddress.pageUrl("https://totum.example/cast", key)

        assertTrue(url, Regex("https://totum\\.example/cast/c/[0-9a-f]{16}/screen#key=$key").matches(url))
        val path = url.substringAfter("https://totum.example").substringBefore('#')
        assertTrue(
            "the guard's tokenless route is ^/cast/(c/[0-9a-f]{16}/.*)$ and nothing else: $path",
            Regex("^/cast/(c/[0-9a-f]{16}/.*)$").containsMatchIn(path),
        )
    }

    @Test
    fun `the session is the same every time for one key and differs between keys`() {
        assertEquals(ScreenAddress.sessionFor(key), ScreenAddress.sessionFor(key))
        assertNotEquals(ScreenAddress.sessionFor(key), ScreenAddress.sessionFor("another-key-1234"))
    }

    @Test
    fun `the session says nothing about the key it came from`() {
        val session = ScreenAddress.sessionFor(key)

        assertEquals(16, session.length)
        assertFalse(session, key.contains(session) || session.contains(key.take(4)))
    }

    @Test
    fun `an address that only looks like the relay is not taken for it`() {
        assertEquals(
            "http://192.168.0.85:8765/screen#key=$key",
            ScreenAddress.pageUrl("http://192.168.0.85:8765", key),
        )
        assertEquals(
            "http://totum.example/cast/screen#key=$key",
            ScreenAddress.pageUrl("http://totum.example/cast", key),
        )
    }
}
