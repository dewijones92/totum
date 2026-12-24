package com.dewijones92.totum.data.pictures

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class HttpPictureSourceTest {

    private val server = MockWebServer()
    private val source = HttpPictureSource({ OkHttpClient() })

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun answer(code: Int, body: String = "", most: Long = 100): PictureAnswer = runBlocking {
        server.enqueue(MockResponse.Builder().code(code).body(body).build())
        source.fetch(server.url("/art.jpg").toString(), most)
    }

    @Test
    fun `a picture's bytes come back`() {
        assertEquals("abc", (answer(200, "abc") as PictureAnswer.Got).bytes.decodeToString())
    }

    @Test
    fun `gone, refused and too big are told apart`() {
        assertEquals(PictureAnswer.No(PictureProblem.GONE), answer(404, "a grey picture"))
        assertEquals(PictureAnswer.No(PictureProblem.GONE), answer(410))
        assertEquals(PictureAnswer.No(PictureProblem.REFUSED), answer(503))
        assertEquals(PictureAnswer.No(PictureProblem.TOO_BIG), answer(200, "x".repeat(101)))
    }

    @Test
    fun `a size the server does not say is still held to the limit`() = runBlocking {
        server.enqueue(MockResponse.Builder().chunkedBody("x".repeat(101), 10).build())

        assertEquals(
            PictureAnswer.No(PictureProblem.TOO_BIG),
            source.fetch(server.url("/art.jpg").toString(), 100),
        )
    }

    @Test
    fun `no server is the network's trouble`() = runBlocking {
        val url = server.url("/art.jpg").toString()
        server.close()

        assertEquals(PictureAnswer.No(PictureProblem.LINK), source.fetch(url, 100))
    }
}
