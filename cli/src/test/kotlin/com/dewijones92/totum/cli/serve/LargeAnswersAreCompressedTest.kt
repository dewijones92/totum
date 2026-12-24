package com.dewijones92.totum.cli.serve

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.zip.GZIPInputStream

class LargeAnswersAreCompressedTest {

    private val large = """{"row":"🔊 a title that repeats"}""".repeat(2_000)
    private val small = """{"ok":true}"""
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/large") { exchange -> exchange.use { it.reply(200, large) } }
        createContext("/small") { exchange -> exchange.use { it.reply(200, small) } }
        start()
    }
    private val http = HttpClient.newHttpClient()

    @After
    fun stop() = server.stop(0)

    private fun get(path: String, accepts: String?): HttpResponse<ByteArray> {
        val request = HttpRequest.newBuilder(URI("http://127.0.0.1:${server.address.port}$path"))
        accepts?.let { request.header("Accept-Encoding", it) }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray())
    }

    private fun HttpResponse<ByteArray>.encoding() = headers().firstValue("Content-Encoding").orElse("none")

    @Test
    fun `a large answer is compressed for a client that takes gzip, and reads back the same`() {
        val answer = get("/large", "br, gzip")

        assertEquals("gzip", answer.encoding())
        assertTrue("${answer.body().size} bytes", answer.body().size < large.toByteArray().size / 5)
        assertArrayEquals(large.toByteArray(), GZIPInputStream(answer.body().inputStream()).readBytes())
    }

    @Test
    fun `a client that does not ask for gzip, or refuses it, gets plain text`() {
        listOf(null, "br", "gzip;q=0").forEach { accepts ->
            val answer = get("/large", accepts)

            assertEquals("$accepts", "none", answer.encoding())
            assertArrayEquals(large.toByteArray(), answer.body())
        }
    }

    @Test
    fun `a small answer is never compressed`() {
        val answer = get("/small", "gzip")

        assertEquals("none", answer.encoding())
        assertEquals(small, answer.body().decodeToString())
    }
}
