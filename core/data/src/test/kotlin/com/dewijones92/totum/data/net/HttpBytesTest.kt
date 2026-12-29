package com.dewijones92.totum.data.net

import com.dewijones92.totum.common.HttpUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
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
    fun `a cancel does not wait for a server that is silent`() = runBlocking {
        val address = HttpUrl.of(server.url("/a.mp3").toString())
        val asking = launch(Dispatchers.IO) {
            OkHttpClient.Builder().readTimeout(0, TimeUnit.SECONDS).build().fetchBytes(address, atMost = 300)
        }
        withContext(Dispatchers.IO) { server.takeRequest() }

        withTimeout(10_000) { asking.cancelAndJoin() }
    }

    @Test
    fun `a server that is not there gives nothing`() = runTest {
        val address = HttpUrl.of(server.url("/a.mp3").toString())
        server.close()
        assertNull(OkHttpClient().fetchBytes(address, atMost = 300))
    }
}
