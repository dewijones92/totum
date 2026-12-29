package com.dewijones92.totum.data.net

import com.dewijones92.totum.common.HttpUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.TimeUnit

class HttpBytesTest {

    private val server = MockWebServer()
    private val sound = ByteArray(300) { it.toByte() }

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private suspend fun fetch(atMost: Long, code: Int = 200): ByteArray? {
        server.enqueue(MockResponse.Builder().code(code).body(Buffer().write(sound)).build())
        return OkHttpClient().fetchBytes(HttpUrl.of(server.url("/a.mp3").toString()), atMost)
    }

    @Test
    fun `a file comes whole, up to the largest size and no further`() = runTest {
        assertArrayEquals(sound, fetch(atMost = 300))
        assertNull(fetch(atMost = 299))
    }

    @Test
    fun `an error page is not a file`() = runTest {
        assertNull(fetch(atMost = 300, code = 404))
    }

    @Test
    fun `a cancel does not wait for a server that says nothing`() = cancelWhileItIsSilent(said = "")

    @Test
    fun `a cancel does not wait for a server that stops in the middle of the file`() =
        cancelWhileItIsSilent(said = "HTTP/1.1 200 OK\r\nContent-Length: 300\r\n\r\nabc")

    private fun cancelWhileItIsSilent(said: String) = runBlocking {
        val waits = CompletableDeferred<Unit>()
        val tellsWhenItWaits = object : EventListener() {
            override fun requestHeadersEnd(call: Call, request: Request) {
                if (said.isEmpty()) waits.complete(Unit)
            }

            override fun responseBodyStart(call: Call) {
                waits.complete(Unit)
            }
        }
        val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).eventListener(tellsWhenItWaits).build()
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { silent ->
            val address = HttpUrl.of("http://127.0.0.1:${silent.localPort}/a.mp3")
            val asking = launch(Dispatchers.IO) { client.fetchBytes(address, atMost = 300) }
            withContext(Dispatchers.IO) { silent.accept() }.use { line ->
                line.getOutputStream().write(said.toByteArray())
                withTimeout(10_000) {
                    waits.await()
                    asking.cancelAndJoin()
                }
            }
        }
    }

    @Test
    fun `a server that is not there gives nothing`() = runTest {
        val address = HttpUrl.of(server.url("/a.mp3").toString())
        server.close()
        assertNull(OkHttpClient().fetchBytes(address, atMost = 300))
    }
}
