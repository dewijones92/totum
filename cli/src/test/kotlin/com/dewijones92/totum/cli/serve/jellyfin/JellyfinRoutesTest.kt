package com.dewijones92.totum.cli.serve.jellyfin

import com.dewijones92.totum.cli.serve.AskServer
import com.dewijones92.totum.cli.serve.Brain
import com.dewijones92.totum.cli.serve.filing.Jellyfin
import com.dewijones92.totum.data.ask.AskAnswer
import com.dewijones92.totum.data.ask.AskRequest
import com.dewijones92.totum.data.ask.VetAnswer
import com.dewijones92.totum.data.ask.VetRequest
import com.dewijones92.totum.data.home.NotSetUpAnswer
import com.dewijones92.totum.data.jellyfin.JellyfinKind
import com.dewijones92.totum.data.jellyfin.JellyfinListing
import com.dewijones92.totum.data.targets.TargetsJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

class JellyfinRoutesTest {

    private val asked = mutableListOf<String>()
    private val authorizations = mutableListOf<String?>()
    private val ranges = mutableListOf<String?>()

    private val series = """
        {"Items":[
          {"Id":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","Name":"Blonk","Type":"Series","ProductionYear":2018,
           "Overview":"Dogs."},
          {"Id":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","Name":"Hoof","Type":"Movie","ProductionYear":1995,
           "RunTimeTicks":102000000000,"Container":"mp4"},
          {"Id":"cccccccccccccccccccccccccccccccc","Name":"Extras","Type":"Folder"},
          {"Name":"no id","Type":"Movie"}
        ],"TotalRecordCount":4}
    """.trimIndent()

    private val bytes = ByteArray(100) { it.toByte() }
    private val poster = ByteArray(40) { (it * 3).toByte() }
    private val noPoster = "dddddddddddddddddddddddddddddddd"

    private var listBody = series

    private val fakeJellyfin = Interceptor { chain ->
        val request = chain.request()
        asked += request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: "")
        authorizations += request.header("Authorization")
        ranges += request.header("Range")
        val ranged = request.header("Range") != null
        val builder = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
        if (request.url.encodedPath.contains("/Images/")) {
            if (request.url.encodedPath.contains(noPoster)) {
                builder.code(404).message("none").body("".toResponseBody("text/plain".toMediaType()))
            } else {
                builder.code(200).message("ok")
                    .header("Content-Type", "image/jpeg")
                    .header("Cache-Control", "public, max-age=3600")
                    .body(poster.toResponseBody("image/jpeg".toMediaType()))
            }
        } else if (request.url.encodedPath.startsWith("/Videos/")) {
            builder.code(if (ranged) 206 else 200).message("ok")
                .header("Content-Type", "video/x-matroska")
                .header("Accept-Ranges", "bytes")
                .apply { if (ranged) header("Content-Range", "bytes 10-19/100") }
                .body(
                    (if (ranged) bytes.copyOfRange(10, 20) else bytes).toResponseBody("video/x-matroska".toMediaType())
                )
        } else {
            builder.code(200).message("ok").body(listBody.toResponseBody("application/json".toMediaType()))
        }
        builder.build()
    }

    private val jellyfin = Jellyfin(
        OkHttpClient.Builder().addInterceptor(fakeJellyfin).build(),
        "http://jellyfin.invalid:8096",
        "secret-key",
        emptyMap(),
    )

    private val noBrain = object : Brain {
        override suspend fun suggest(request: AskRequest) = AskAnswer(emptyList())
        override suspend fun vet(request: VetRequest) = VetAnswer(emptyList())
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val server = AskServer(noBrain, scope, null, listOf(JellyfinRoutes(JellyfinBrowse(jellyfin)))).start(0)
    private val base = "http://localhost:${server.address.port}"
    private val http = HttpClient.newHttpClient()

    @After
    fun stop() {
        server.stop(0)
        scope.cancel()
    }

    private fun get(path: String, range: String? = null): HttpResponse<ByteArray> {
        val builder = HttpRequest.newBuilder(URI.create(base + path)).GET()
        range?.let { builder.header("Range", it) }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray())
    }

    @Test
    fun `the top level lists films and series, read from Jellyfin with the Pi's key and no key in the answer`() {
        val answer = get("/jellyfin/browse")

        val listing = TargetsJson.decodeFromString(JellyfinListing.serializer(), String(answer.body()))
        assertEquals(200, answer.statusCode())
        assertEquals(listOf("Blonk", "Hoof", "Extras"), listing.items.map { it.name })
        assertEquals(
            listOf(JellyfinKind.SERIES, JellyfinKind.MOVIE, JellyfinKind.OTHER),
            listing.items.map { it.kind },
        )
        assertEquals(102_000_000_000L / 10_000, listing.items[1].runtimeMs)
        assertEquals("MediaBrowser Token=\"secret-key\"", authorizations.single())
        assertFalse(String(answer.body()).contains("secret-key"))
        assertTrue(asked.single().startsWith("/Items?Recursive=true&IncludeItemTypes=Movie,Series"))
    }

    @Test
    fun `a parent is browsed by its children, and only a real id is accepted`() {
        get("/jellyfin/browse?parent=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")

        assertTrue(asked.single().startsWith("/Items?ParentId=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa&SortBy="))

        val refused = get("/jellyfin/browse?parent=x%26api_key%3Dother")

        assertEquals(400, refused.statusCode())
        assertEquals(1, asked.size)
    }

    @Test
    fun `a search asks Jellyfin for films, series and episodes by the term, encoded, and echoes the term back`() {
        val answer = get("/jellyfin/browse?search=spinel%20tub%20%26%20co")

        val listing = TargetsJson.decodeFromString(JellyfinListing.serializer(), String(answer.body()))
        assertEquals(200, answer.statusCode())
        assertEquals("spinel tub & co", listing.search)
        assertEquals("MediaBrowser Token=\"secret-key\"", authorizations.single())
        val sent = asked.single()
        assertTrue(sent, sent.startsWith("/Items?Recursive=true&IncludeItemTypes=Movie,Series,Episode"))
        assertTrue(sent, sent.contains("&Limit=50"))
        assertTrue(sent, sent.endsWith("&SearchTerm=spinel%20tub%20%26%20co"))
        assertFalse(String(answer.body()).contains("secret-key"))
    }

    @Test
    fun `a search answer keeps the series that matched beside the films and episodes`() {
        val answer = get("/jellyfin/browse?search=blonk")

        val listing = TargetsJson.decodeFromString(JellyfinListing.serializer(), String(answer.body()))
        assertEquals(200, answer.statusCode())
        assertEquals("blonk", listing.search)
        assertEquals(
            listOf(JellyfinKind.SERIES, JellyfinKind.MOVIE),
            listing.items.map { it.kind }.filter { it != JellyfinKind.OTHER },
        )
        assertEquals("Blonk", listing.items.first { it.kind == JellyfinKind.SERIES }.name)
    }

    @Test
    fun `a blank search is refused before Jellyfin is asked`() {
        val refused = get("/jellyfin/browse?search=%20%20")

        assertEquals(400, refused.statusCode())
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a search with Jellyfin not answering is a bad gateway with the reason`() {
        listBody = "<html>sign in</html>"

        val answer = get("/jellyfin/browse?search=hoof")

        assertEquals(502, answer.statusCode())
        assertTrue(String(answer.body()), String(answer.body()).contains("not a library listing"))
    }

    @Test
    fun `a stream is Jellyfin's own file, with the player's range passed through and sent back`() {
        val whole = get("/jellyfin/stream/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb.mp4")
        val part = get("/jellyfin/stream/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb.mp4", range = "bytes=10-19")

        assertEquals(200, whole.statusCode())
        assertEquals(100, whole.body().size)
        assertEquals(206, part.statusCode())
        assertEquals(bytes.copyOfRange(10, 20).toList(), part.body().toList())
        assertEquals("bytes 10-19/100", part.headers().firstValue("Content-Range").get())
        assertEquals(listOf(null, "bytes=10-19"), ranges)
        assertTrue(asked.all { it.startsWith("/Videos/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb/stream?static=true") })
    }

    @Test
    fun `a poster is Jellyfin's primary image, read with the Pi's key and sent back with its type`() {
        val answer = get("/jellyfin/image/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")

        assertEquals(200, answer.statusCode())
        assertEquals("image/jpeg", answer.headers().firstValue("Content-Type").get())
        assertEquals("public, max-age=3600", answer.headers().firstValue("Cache-Control").get())
        assertEquals(poster.toList(), answer.body().toList())
        assertEquals("MediaBrowser Token=\"secret-key\"", authorizations.single())
        assertTrue(asked.single(), asked.single().startsWith("/Items/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb/Images/Primary"))
        assertFalse(answer.headers().map().toString().contains("secret-key"))
    }

    @Test
    fun `an item with no poster is a plain not found, which the image loader shows as no picture`() {
        val answer = get("/jellyfin/image/$noPoster")

        assertEquals(404, answer.statusCode())
    }

    @Test
    fun `an image path that is not an item is refused before Jellyfin is asked`() {
        val refused = get("/jellyfin/image/..%2F..%2Fetc")

        assertEquals(400, refused.statusCode())
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a stream path that is not an item is refused before Jellyfin is asked`() {
        val refused = get("/jellyfin/stream/..%2F..%2Fetc.mkv")

        assertEquals(400, refused.statusCode())
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a listing is read a page at a time, and says where the next page starts`() {
        listBody = series.replace("\"TotalRecordCount\":4", "\"TotalRecordCount\":250")

        val first = TargetsJson.decodeFromString(JellyfinListing.serializer(), String(get("/jellyfin/browse").body()))
        val second = get("/jellyfin/browse?start=4")

        assertEquals(4, first.next)
        assertEquals(250, first.total)
        assertTrue(asked[0].endsWith("&Limit=100&StartIndex=0"))
        assertEquals(200, second.statusCode())
        assertTrue(asked[1].endsWith("&Limit=100&StartIndex=4"))
    }

    @Test
    fun `the last page has no next`() {
        val listing = TargetsJson.decodeFromString(JellyfinListing.serializer(), String(get("/jellyfin/browse").body()))

        assertEquals(null, listing.next)
    }

    @Test
    fun `an answer that is not a library listing is an error, not an empty library`() {
        listBody = "<html><body>Please sign in</body></html>"

        val answer = get("/jellyfin/browse")

        assertEquals(502, answer.statusCode())
        assertTrue(String(answer.body()), String(answer.body()).contains("not a library listing"))
    }

    @Test
    fun `a Pi with no Jellyfin says so plainly instead of no such route`() {
        val bare = AskServer(noBrain, scope, null, listOf(JellyfinNotSetUp())).start(0)
        try {
            val answer = http.send(
                HttpRequest.newBuilder(
                    URI.create("http://localhost:${bare.address.port}/jellyfin/browse")
                ).GET().build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            val image = http.send(
                HttpRequest.newBuilder(
                    URI.create("http://localhost:${bare.address.port}/jellyfin/image/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
                ).GET().build(),
                HttpResponse.BodyHandlers.ofString(),
            )

            assertEquals(503, answer.statusCode())
            assertEquals(503, image.statusCode())
            assertTrue(answer.body(), answer.body().contains("Jellyfin isn't set up on the home server"))
            assertTrue(answer.body(), NotSetUpAnswer.isSaidIn(answer.body()))
        } finally {
            bare.stop(0)
        }
    }
}
