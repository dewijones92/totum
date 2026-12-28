package com.dewijones92.totum.data.net

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.rss.RssParseResult
import com.dewijones92.totum.data.rss.RssParser
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.Charset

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

    private fun feedIn(label: String, title: String) =
        """<?xml version="1.0" encoding="$label"?><rss version="2.0"><channel><title>$title</title></channel></rss>"""

    private fun answer(bytes: ByteArray, contentType: String?) {
        val response = MockResponse.Builder().code(200).body(Buffer().write(bytes))
        contentType?.let { response.setHeader("Content-Type", it) }
        server.enqueue(response.build())
    }

    private suspend fun titleRead(): String {
        val body = (fetcher.fetch(url()) as FetchResult.Success).body
        return (RssParser().parse(body) as RssParseResult.Success).feed.title
    }

    @Test
    fun `a feed that names its own encoding is read in it when the server names none`() = runTest {
        answer(feedIn("ISO-8859-1", "Caffè").toByteArray(Charsets.ISO_8859_1), "application/rss+xml")
        answer(feedIn("windows-1251", "Привет").toByteArray(Charset.forName("windows-1251")), null)

        assertEquals("Caffè", titleRead())
        assertEquals("Привет", titleRead())
    }

    @Test
    fun `the encoding the server names is the one used, whatever the feed says`() = runTest {
        answer(feedIn("ISO-8859-1", "Caffè").toByteArray(Charsets.UTF_8), "text/xml; charset=utf-8")

        assertEquals("Caffè", titleRead())
    }

    @Test
    fun `a feed with a blank line before its XML declaration is read`() = runTest {
        answer(("\n" + feedIn("UTF-8", "Caffè")).toByteArray(Charsets.UTF_8), null)

        assertEquals("Caffè", titleRead())
    }

    @Test
    fun `a server that wants quiet says for how long`() = runTest {
        listOf("90", "Sat, 26 Dec 2026 16:00:00 GMT").forEach {
            server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", it).build())
        }

        assertEquals(FetchResult.Failure("HTTP 429", httpStatus = 429, retryAfterS = 90), fetcher.fetch(url()))
        assertEquals(FetchResult.Failure("HTTP 429", httpStatus = 429), fetcher.fetch(url()))
    }
}
