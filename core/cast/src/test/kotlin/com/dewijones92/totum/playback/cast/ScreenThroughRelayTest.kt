package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class ScreenThroughRelayTest {

    private val key = "k3ynotguessable9"
    private val session = ScreenAddress.sessionFor(key)
    private var now = 1_000L
    private val link = ScreenLink(key, { "<html>receiver</html>".toByteArray() }, { now }, pollWaitMs = 0)

    private fun ask(path: String) = link.replyTo(HttpRequest("GET", path, emptyMap(), "10.13.13.1"))

    private fun HttpReply?.text(): String {
        val reply = requireNotNull(this) { "the screen link did not answer (null)" }
        return String((reply as HttpReply.Bytes).body)
    }

    @Test
    fun `the page is served under the session path the home server passes through`() {
        assertTrue(ask("/c/$session/screen").text().contains("receiver"))
    }

    @Test
    fun `every call works under the session path, with its query string and its key`() {
        val hello = ask("/c/$session/screen/hello?key=$key&name=Dewi%27s%20PC&id=pc1").text()

        assertTrue(hello, hello.contains("\"id\":\"pc1\""))
        assertEquals(listOf("Dewi's PC"), link.present().map { it.name })
        assertEquals("[]", ask("/c/$session/screen/poll?key=$key&id=pc1&after=0").text())
        assertEquals(Http.CLIENT_ERROR, (ask("/c/$session/screen/hello?key=wrong&id=pc1") as HttpReply.Bytes).status)
    }

    @Test
    fun `a session path that is not this phone's screen is not ours to answer`() {
        assertNull(ask("/c/0123456789abcdef/screen"))
        assertNull(ask("/c/0123456789abcdef/screen/hello?key=$key&id=pc1"))
        assertEquals(emptyList<Screen>(), link.present())
    }

    @Test
    fun `the session path alone, or with anything but the screen's own paths, is not the page`() {
        assertNull(ask("/c/$session"))
        assertNull(ask("/c/$session/"))
        assertNull(ask("/c/$session/manifest.mpd"))
        assertNull(ask("/c/${session}0/screen"))
    }

    @Test
    fun `the plain screen path still works on the home network`() {
        assertTrue(ask("/screen").text().contains("receiver"))
        assertTrue(ask("/screen/hello?key=$key&id=pc1").text().contains("pc1"))
    }

    @Test
    fun `the Pi's own page has no key, so it has no session path to answer`() {
        val pi = ScreenLink(null, { "<html>pi</html>".toByteArray() }, { now }, pollWaitMs = 0, host = ScreenHost.PI)

        assertNull(pi.replyTo(HttpRequest("GET", "/c/$session/screen", emptyMap(), "192.168.0.20")))
    }

    @Test
    fun `the page makes its calls under its own path, never at the origin's root, which the home server refuses`() {
        val page = String(ScreenPage.bundled())

        assertFalse(page, page.contains("fetch('/screen/"))
        assertFalse(page, page.contains("sendBeacon('/screen/"))
        assertTrue(page.contains("fetch(base + '/screen/'"))
        assertTrue(page.contains("sendBeacon(base + '/screen/bye?'"))
    }

    @Test
    fun `over a real socket a browser behind the relay says hello and hears back, query string and all`() {
        val nothing = HttpReply.Bytes(Http.NOT_FOUND, "text/plain", ByteArray(0))
        val server = CastHttpServer(handle = { request -> link.replyTo(request) ?: nothing })
        val port = server.start(0)
        try {
            val hello = get(port, "/c/$session/screen/hello?key=$key&name=PC&id=pc1&tab=t1")
            val page = get(port, "/c/$session/screen")
            val stray = get(port, "/c/0123456789abcdef/screen")

            assertEquals(200, hello.first)
            assertTrue(hello.second, hello.second.contains("\"id\":\"pc1\""))
            assertEquals(200, page.first)
            assertTrue(page.second.contains("receiver"))
            assertEquals(404, stray.first)
        } finally {
            server.stop()
        }
    }

    private fun get(port: Int, path: String): Pair<Int, String> {
        val connection = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        return try {
            val code = connection.responseCode
            val stream = if (code < Http.CLIENT_ERROR) connection.inputStream else connection.errorStream
            code to stream?.bufferedReader()?.readText().orEmpty()
        } finally {
            connection.disconnect()
        }
    }
}
