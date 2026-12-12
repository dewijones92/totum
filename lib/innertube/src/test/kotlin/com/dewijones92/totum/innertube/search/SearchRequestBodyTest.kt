package com.dewijones92.totum.innertube.search

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.browse.InnerTubeClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

class SearchRequestBodyTest {

    private val server = MockWebServer()
    private val deviceLocale: Locale = Locale.getDefault()

    @Before fun setUp() = server.start()

    @After
    fun tearDown() {
        Locale.setDefault(deviceLocale)
        server.close()
    }

    private fun search(token: AccessToken? = null) = HttpYouTubeSearch(
        InnerTubeClient(OkHttpClient(), searchUrl = server.url("/search").toString()),
        token = { token },
    )

    private fun clientOf(body: String): JsonObject =
        Json.parseToJsonElement(body).jsonObject["context"]!!.jsonObject["client"]!!.jsonObject

    private fun sentBody(): String = checkNotNull(server.takeRequest().body?.utf8()) { "no request body" }

    private fun answer() = server.enqueue(MockResponse.Builder().code(200).body(EMPTY_PAGE).build())

    @Test
    fun `an anonymous search says the device's language and region`() = runBlocking {
        Locale.setDefault(Locale.UK)
        answer()

        search().searchVideos("five hungry ants", limit = 5)

        val client = clientOf(sentBody())
        assertEquals("WEB", client["clientName"]?.jsonPrimitive?.content)
        assertEquals("en-GB", client["hl"]?.jsonPrimitive?.content)
        assertEquals("GB", client["gl"]?.jsonPrimitive?.content)
    }

    @Test
    fun `a signed-in search says it too, on the TV client`() = runBlocking {
        Locale.setDefault(Locale.UK)
        answer()
        answer()

        search(AccessToken("secret")).searchVideos("five hungry ants", limit = 5)

        val client = clientOf(sentBody())
        assertEquals("TVHTML5", client["clientName"]?.jsonPrimitive?.content)
        assertEquals("en-GB", client["hl"]?.jsonPrimitive?.content)
        assertEquals("GB", client["gl"]?.jsonPrimitive?.content)
    }

    @Test
    fun `a later page asks from the same place as the first`() = runBlocking {
        Locale.setDefault(Locale.UK)
        answer()

        search().searchVideos("five hungry ants", limit = 5, after = PageToken("next-page-token"))

        val client = clientOf(sentBody())
        assertEquals("en-GB", client["hl"]?.jsonPrimitive?.content)
        assertEquals("GB", client["gl"]?.jsonPrimitive?.content)
    }

    @Test
    fun `a device in another language still asks in English, from its own country`() = runBlocking {
        Locale.setDefault(Locale.GERMANY)
        answer()

        search().searchVideos("five hungry ants", limit = 5)

        val client = clientOf(sentBody())
        assertEquals("the parsers read English dates and counts", "en", client["hl"]?.jsonPrimitive?.content)
        assertEquals("DE", client["gl"]?.jsonPrimitive?.content)
    }

    @Test
    fun `a locale with no country sends no region at all`() = runBlocking {
        Locale.setDefault(Locale.ENGLISH)
        answer()

        search().searchVideos("five hungry ants", limit = 5)

        val client = clientOf(sentBody())
        assertEquals("en", client["hl"]?.jsonPrimitive?.content)
        assertNull("a guessed region is worse than none", client["gl"])
    }

    @Test
    fun `the anonymous search no longer presents a client from July 2024`() = runBlocking {
        Locale.setDefault(Locale.UK)
        answer()

        search().searchVideos("five hungry ants", limit = 5)

        val version = clientOf(sentBody())["clientVersion"]?.jsonPrimitive?.content.orEmpty()
        assertNotEquals("2.20240726.00.00", version)
        assertFalse("not a WEB client version: $version", version.isBlank() || !version.startsWith("2."))
    }

    @Test
    fun `the query and nothing else about the search is sent as before`() = runBlocking {
        Locale.setDefault(Locale.UK)
        answer()

        search().searchVideos("five hungry ants", limit = 5)

        val body = Json.parseToJsonElement(sentBody()).jsonObject
        assertEquals("five hungry ants", body["query"]?.jsonPrimitive?.content)
        assertEquals(setOf("context", "query"), body.keys)
    }

    @Test
    fun `the version a search presents is the one the repo keeps for the website`() = runBlocking {
        Locale.setDefault(Locale.UK)
        answer()

        search().searchVideos("five hungry ants", limit = 5)

        val version = clientOf(sentBody())["clientVersion"]?.jsonPrimitive?.content
        assertEquals(InnerTubeClient.WEB_SITE_CLIENT_VERSION, version)
    }

    @Test
    fun `every search says in the log who answered, for whom, from where and how many results`() = runBlocking {
        Locale.setDefault(Locale.UK)
        Breadcrumbs.clear()
        server.enqueue(MockResponse.Builder().code(400).body("nope").build())
        server.enqueue(MockResponse.Builder().code(200).body(ONE_RESULT).build())

        search(AccessToken("secret")).searchVideos("five hungry ants", limit = 5)

        val line = Breadcrumbs.snapshot().last { it.tag == "search" }.message
        assertTrue(line, "answered by WEB anonymous" in line)
        assertTrue(line, "signed_in=true" in line)
        assertTrue(line, "hl=en-GB gl=GB" in line)
        assertTrue(line, "results=1" in line)
        assertTrue(line, "queryChars=16" in line)
        assertTrue("says why the signed-in search was not used: $line", "it was refused" in line)
        assertFalse("the query itself is not logged here: $line", "five hungry ants" in line)
    }

    @Test
    fun `a signed-in search that answers says so`() = runBlocking {
        Locale.setDefault(Locale.UK)
        Breadcrumbs.clear()
        server.enqueue(MockResponse.Builder().code(200).body(ONE_RESULT).build())

        search(AccessToken("secret")).searchVideos("five hungry ants", limit = 5)

        val line = Breadcrumbs.snapshot().last { it.tag == "search" }.message
        assertTrue(line, "answered by TV signed-in" in line)
        assertFalse("nothing was skipped: $line", "was not used" in line)
    }

    private companion object {
        const val EMPTY_PAGE = """{"contents":{"someUnknownRenderer":{}}}"""
        const val ONE_RESULT = """
            {"contents":{"twoColumnSearchResultsRenderer":{"primaryContents":{"sectionListRenderer":
            {"contents":[{"itemSectionRenderer":{"contents":[{"videoRenderer":{
              "videoId":"abc12345678",
              "title":{"runs":[{"text":"Five Hungry Ants"}]},
              "ownerText":{"runs":[{"text":"Some Channel"}]},
              "lengthText":{"simpleText":"2:54"}
            }}]}}]}}}}}
        """
    }
}
