package com.dewijones92.totum.data.phone.google

import com.dewijones92.totum.common.Breadcrumbs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL

class LoopbackRedirectTest {

    private fun LoopbackRedirect.port(): Int = redirectUri.substringAfterLast(':').trimEnd('/').toInt()

    private fun get(port: Int, pathAndQuery: String): String {
        val connection = URL("http://127.0.0.1:$port$pathAndQuery").openConnection() as HttpURLConnection
        connection.readTimeout = 5_000
        return try {
            connection.inputStream.bufferedReader().readText()
        } catch (missing: java.io.FileNotFoundException) {
            "404 ${missing.message}"
        } finally {
            connection.disconnect()
        }
    }

    private fun refuses(port: Int): Boolean = try {
        Socket(InetAddress.getLoopbackAddress(), port).close()
        false
    } catch (_: ConnectException) {
        true
    }

    @Test
    fun `the listener is on the IPv4 address the redirect names, never on whatever loopback the phone prefers`() {
        LoopbackRedirect("expected").use { redirect ->
            assertEquals("127.0.0.1", redirect.boundTo)
            assertTrue(redirect.redirectUri, redirect.redirectUri.startsWith("http://127.0.0.1:"))
        }
    }

    @Test
    fun `a browser connection that sends nothing does not use up the one redirect`() = runBlocking {
        LoopbackRedirect("expected").use { redirect ->
            val port = redirect.port()
            val waiting = async(Dispatchers.IO) { redirect.await(10_000) }
            val speculative = Socket(InetAddress.getLoopbackAddress(), port)
            delay(200)
            withContext(Dispatchers.IO) { get(port, "/?state=expected&code=4%2Freal") }

            val outcome = withTimeoutOrNull(4_000) { waiting.await() }
            speculative.close()
            assertEquals(AuthRedirect.Code("4/real"), outcome)
        }
    }

    @Test
    fun `a request for the icon or anything else is answered and the listener keeps waiting`() = runBlocking {
        LoopbackRedirect("expected").use { redirect ->
            val port = redirect.port()
            val waiting = async(Dispatchers.IO) { redirect.await(10_000) }
            withContext(Dispatchers.IO) { get(port, "/favicon.ico") }
            withContext(Dispatchers.IO) { get(port, "/") }
            withContext(Dispatchers.IO) { get(port, "/?state=expected&code=4%2Fafter-noise") }

            assertEquals(AuthRedirect.Code("4/after-noise"), withTimeoutOrNull(4_000) { waiting.await() })
        }
    }

    @Test
    fun `the listener is still open most of the way through its window and refuses once the window is over`() =
        runBlocking {
            LoopbackRedirect("expected").use { redirect ->
                val port = redirect.port()
                val waiting = async(Dispatchers.IO) { redirect.await(2_000) }
                delay(1_400)
                assertTrue("still open at 70% of the window", !refuses(port))
                get(port, "/favicon.ico")

                assertEquals(AuthRedirect.TimedOut, withTimeoutOrNull(5_000) { waiting.await() })
                assertTrue("closed once the window is over", refuses(port))
            }
        }

    @Test
    fun `cancelling the wait closes the listener at once`() = runBlocking {
        LoopbackRedirect("expected").use { redirect ->
            val port = redirect.port()
            val waiting = launch(Dispatchers.IO) { redirect.await(60_000) }
            delay(300)
            waiting.cancel()

            assertNotNull("the cancelled wait finished", withTimeoutOrNull(3_000) { waiting.join() })
            assertTrue("a cancelled sign-in leaves no listener behind", refuses(port))
        }
    }

    @Test
    fun `the redirect closes the listener, so a second browser visit is refused`() = runBlocking {
        LoopbackRedirect("expected").use { redirect ->
            val port = redirect.port()
            val waiting = async(Dispatchers.IO) { redirect.await(10_000) }
            withContext(Dispatchers.IO) { get(port, "/?state=expected&code=c") }
            assertEquals(AuthRedirect.Code("c"), withTimeoutOrNull(4_000) { waiting.await() })

            assertTrue(refuses(port))
        }
    }

    @Test
    fun `the log says when it opened and how it ended, and never carries the code`() = runBlocking {
        LoopbackRedirect("expected").use { redirect ->
            val port = redirect.port()
            val waiting = async(Dispatchers.IO) { redirect.await(10_000) }
            withContext(Dispatchers.IO) { get(port, "/?state=expected&code=SECRET-CODE") }
            waiting.await()
        }

        val lines = Breadcrumbs.snapshot().filter { it.tag == "google-photos" }.map { it.message }
        assertTrue(lines.toString(), lines.any { it.contains("listening on 127.0.0.1:") })
        assertTrue(lines.toString(), lines.any { it.contains("redirect arrived") })
        assertTrue(lines.toString(), lines.any { it.contains("listener closed") })
        assertNull(lines.firstOrNull { it.contains("SECRET-CODE") })
        if (lines.isEmpty()) fail("nothing was logged")
    }
}
