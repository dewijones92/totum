package com.dewijones92.totum.data.net

import com.dewijones92.totum.common.HttpUrl
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OkHttpTextFetcherTest {

    private val server = MockWebServer()
    private val fetcher = OkHttpTextFetcher(OkHttpClient())

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun url(path: String = "/feed.xml") = HttpUrl.of(server.url(path).toString())

    @Test
    fun `a full answer carries the ETag and Last-Modified the server gave`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body("<rss/>")
                .addHeader("ETag", "\"abc\"").addHeader("Last-Modified", "Mon, 07 Dec 2026 10:00:00 GMT").build()
        )

        val got = fetcher.fetchIfChanged(url(), FeedValidators.NONE)

        assertEquals(
            ConditionalFetch.Changed("<rss/>", FeedValidators("\"abc\"", "Mon, 07 Dec 2026 10:00:00 GMT")),
            got,
        )
        val sent = server.takeRequest()
        assertNull(sent.headers["If-None-Match"])
        assertNull(sent.headers["If-Modified-Since"])
    }

    @Test
    fun `the validators go back as If-None-Match and If-Modified-Since and a 304 is not modified`() = runTest {
        server.enqueue(MockResponse.Builder().code(304).build())

        val got = fetcher.fetchIfChanged(url(), FeedValidators("\"abc\"", "Mon, 07 Dec 2026 10:00:00 GMT"))

        assertEquals(ConditionalFetch.NotModified, got)
        val sent = server.takeRequest()
        assertEquals("\"abc\"", sent.headers["If-None-Match"])
        assertEquals("Mon, 07 Dec 2026 10:00:00 GMT", sent.headers["If-Modified-Since"])
    }

    @Test
    fun `only the validators the server gave are sent`() = runTest {
        server.enqueue(MockResponse.Builder().code(304).build())

        fetcher.fetchIfChanged(url(), FeedValidators(etag = "\"abc\""))

        val sent = server.takeRequest()
        assertEquals("\"abc\"", sent.headers["If-None-Match"])
        assertNull(sent.headers["If-Modified-Since"])
    }

    @Test
    fun `a server error is a failure with its status, not not-modified`() = runTest {
        server.enqueue(MockResponse.Builder().code(503).build())

        val got = fetcher.fetchIfChanged(url(), FeedValidators("\"abc\"", null))

        assertEquals(ConditionalFetch.Failed(FetchResult.Failure("HTTP 503", 503)), got)
    }

    @Test
    fun `a plain fetch is unchanged, and a 304 to a request that asked nothing is a failure`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("hello").build())
        server.enqueue(MockResponse.Builder().code(304).build())

        assertEquals(FetchResult.Success("hello"), fetcher.fetch(url("/a")))
        assertEquals(FetchResult.Failure("HTTP 304", 304), fetcher.fetch(url("/b")))
        assertNull(server.takeRequest().headers["If-None-Match"])
    }

    @Test
    fun `a fetcher that cannot ask answers a conditional fetch with the whole document`() = runTest {
        val plain = HttpTextFetcher { FetchResult.Success("whole") }

        val got = plain.fetchIfChanged(HttpUrl.of("https://x.test/f"), FeedValidators("\"abc\"", null))

        assertEquals(ConditionalFetch.Changed("whole", FeedValidators.NONE), got)
        assertTrue(FeedValidators.NONE.isEmpty)
    }
}
