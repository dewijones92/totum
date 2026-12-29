package com.dewijones92.totum.cli.serve.jellyfin

import com.dewijones92.totum.cli.serve.filing.Jellyfin
import com.dewijones92.totum.data.home.NotSetUpAnswer
import com.dewijones92.totum.data.jellyfin.JellyfinProgress
import com.dewijones92.totum.data.jellyfin.JellyfinProgressList
import com.dewijones92.totum.data.targets.TargetsJson
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.time.Instant

class JellyfinProgressSyncTest {

    private val film = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
    private val me = "11111111111111111111111111111111"

    private class Held(var ticks: Long, var played: Boolean, var last: String?, val runTicks: Long)

    private val held = mutableMapOf(
        film to Held(
            ticks = 600_000_000L,
            played = false,
            last = "2026-12-11T10:00:00.0000000Z",
            runTicks = 72_000_000_000L,
        ),
    )
    private val asked = mutableListOf<String>()
    private val writes = mutableListOf<String>()
    private var users = """[{"Id":"$me","Name":"home","Policy":{"IsDisabled":false}}]"""
    private var userItemsRouteExists = true
    private var itemsAnswer = true

    private val fake = Interceptor { chain ->
        val request = chain.request()
        val path = request.url.encodedPath
        asked += path + (request.url.encodedQuery?.let { "?$it" } ?: "")
        val builder = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
        fun json(code: Int, text: String) =
            builder.code(code).message("x").body(text.toResponseBody("application/json".toMediaType())).build()
        when {
            path == "/Users" -> json(if (users.isEmpty()) 500 else 200, users)
            path == "/Items" && !itemsAnswer -> json(500, "")
            path == "/Items" -> {
                val ids = request.url.queryParameter("Ids").orEmpty().split(',')
                val items = ids.mapNotNull { id ->
                    held[id]?.let {
                        val lastPlayed = it.last?.let { l -> ""","LastPlayedDate":"$l"""" }.orEmpty()
                        """{"Id":"$id","RunTimeTicks":${it.runTicks},"UserData":""" +
                            """{"PlaybackPositionTicks":${it.ticks},"Played":${it.played}$lastPlayed}}"""
                    }
                }
                json(200, """{"Items":[${items.joinToString(",")}]}""")
            }
            request.method == "POST" && (path.startsWith("/UserItems/") || path.startsWith("/Users/$me/Items/")) -> {
                if (path.startsWith("/UserItems/") && !userItemsRouteExists) {
                    json(404, "")
                } else {
                    val buffer = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
                    writes += path + " " + buffer
                    val id = path.substringAfter("Items/").substringBefore("/UserData").let {
                        if (path.startsWith(
                                "/UserItems/"
                            )
                        ) {
                            path.removePrefix("/UserItems/").substringBefore("/")
                        } else {
                            it
                        }
                    }
                    val body = Json.parseToJsonElement(buffer).jsonObject
                    held.getValue(id).apply {
                        ticks = body.getValue("PlaybackPositionTicks").jsonPrimitive.content.toLong()
                        played = body.getValue("Played").jsonPrimitive.content.toBoolean()
                        last = body.getValue("LastPlayedDate").jsonPrimitive.content
                    }
                    json(200, "{}")
                }
            }
            else -> json(404, "")
        }
    }

    private val jellyfin = Jellyfin(
        OkHttpClient.Builder().addInterceptor(fake).build(),
        "http://j.invalid",
        "k",
        emptyMap()
    )
    private fun sync(hint: String? = null) = JellyfinProgressSync(jellyfin, hint, clock = { NOW })
    private val server = lazy {
        val routes = JellyfinRoutes(
            JellyfinBrowse(jellyfin),
            JellyfinProgressSync(jellyfin, null, clock = { NOW }),
        )
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { e ->
                routes.handle(e, e.requestMethod, e.requestURI.path)
                e.close()
            }
            start()
        }
    }

    @After
    fun stop() {
        if (server.isInitialized()) server.value.stop(0)
    }

    private fun at(text: String) = Instant.parse(text).toEpochMilli()

    @Test
    fun `a position is read in milliseconds with the time Jellyfin last saw it and the length`() {
        val row = sync().read(listOf(film)).orEmpty().single()
        assertEquals(60_000L, row.positionMs)
        assertEquals(7_200_000L, row.durationMs)
        assertEquals(at("2026-12-11T10:00:00Z"), row.atMs)
        assertEquals(false, row.played)
    }

    @Test
    fun `the only enabled Jellyfin user is used, and a named one when there are several`() {
        users = """[{"Id":"$me","Name":"home"},{"Id":"22222222222222222222222222222222","Name":"kid"}]"""
        assertNull(sync().userId())
        assertEquals("22222222222222222222222222222222", sync("kid").userId())
        users = """[{"Id":"$me","Name":"home"},{"Id":"2","Name":"old","Policy":{"IsDisabled":true}}]"""
        assertEquals(me, sync().userId())
    }

    @Test
    fun `a newer position from the phone is written to Jellyfin as ticks with its own time`() {
        val sent = JellyfinProgress(
            film,
            positionMs = 90_000,
            durationMs = 7_200_000,
            played = false,
            atMs = at("2026-12-11T11:00:00Z")
        )
        val now = sync().write(sent)!!
        assertEquals(90_000L, now.positionMs)
        assertEquals(900_000_000L, held.getValue(film).ticks)
        assertTrue(writes.single(), "\"PlaybackPositionTicks\":900000000" in writes.single())
        assertTrue(writes.single(), "2026-12-11T11:00:00Z" in writes.single())
    }

    @Test
    fun `an older position from the phone does not overwrite a newer one in Jellyfin and the newer one is returned`() {
        val sent = JellyfinProgress(film, positionMs = 10_000, atMs = at("2026-12-11T09:00:00Z"))
        val now = sync().write(sent)!!
        assertTrue(writes.isEmpty())
        assertEquals(60_000L, now.positionMs)
        assertEquals(600_000_000L, held.getValue(film).ticks)
    }

    @Test
    fun `a position is not written when Jellyfin's own, maybe newer, cannot be read`() {
        itemsAnswer = false
        assertNull(sync().write(JellyfinProgress(film, positionMs = 10_000, atMs = at("2026-12-11T09:00:00Z"))))
        assertTrue(writes.isEmpty())
    }

    @Test
    fun `an older route is tried when the new one is not there`() {
        userItemsRouteExists = false
        sync().write(JellyfinProgress(film, positionMs = 120_000, atMs = at("2026-12-11T12:00:00Z")))
        assertTrue(writes.single(), writes.single().startsWith("/Users/$me/Items/$film/UserData"))
        assertEquals(1_200_000_000L, held.getValue(film).ticks)
    }

    @Test
    fun `played is carried both ways`() {
        sync().write(JellyfinProgress(film, positionMs = 0, played = true, atMs = at("2026-12-11T12:00:00Z")))
        assertEquals(true, held.getValue(film).played)
        assertEquals(true, sync().read(listOf(film)).orEmpty().single().played)
    }

    @Test
    fun `an item that is not a Jellyfin id is never asked about`() {
        assertEquals(emptyList<JellyfinProgress>(), sync().read(listOf("../etc", "jellyfin:abc")))
        assertTrue(asked.none { it.startsWith("/Items") })
    }

    @Test
    fun `the route answers GET with the positions and POST with what Jellyfin now holds`() {
        val base = "http://127.0.0.1:${server.value.address.port}"
        val http = OkHttpClient()
        val got = http.newCall(Request.Builder().url("$base/jellyfin/progress?ids=$film").build()).execute().use {
            assertEquals(200, it.code)
            TargetsJson.decodeFromString(JellyfinProgressList.serializer(), it.body.string())
        }
        assertEquals(60_000L, got.progress.single().positionMs)
        val body = TargetsJson.encodeToString(
            JellyfinProgress.serializer(),
            JellyfinProgress(film, positionMs = 30_000, atMs = at("2026-12-11T13:00:00Z")),
        )
        val posted = http.newCall(
            Request.Builder().url(
                "$base/jellyfin/progress"
            ).post(body.toRequestBody("application/json".toMediaType())).build()
        ).execute().use { it.code to it.body.string() }
        assertEquals(200, posted.first)
        assertEquals(300_000_000L, held.getValue(film).ticks)
        val bad = http.newCall(
            Request.Builder().url("$base/jellyfin/progress")
                .post("""{"id":"../x","positionMs":5}""".toRequestBody("application/json".toMediaType())).build()
        ).execute().use { it.code }
        assertEquals(400, bad)
    }

    /** The phone stops asking for a while once it hears that nobody is set up, so nothing else may say that. */
    @Test
    fun `a Jellyfin that does not answer yet is no Jellyfin without a user`() {
        fun answer() = OkHttpClient().newCall(
            Request.Builder().url("http://127.0.0.1:${server.value.address.port}/jellyfin/progress?ids=$film").build(),
        ).execute().use { it.code to NotSetUpAnswer.isSaidIn(it.body.string()) }
        val home = users

        users = ""
        assertEquals("it is down", 502 to false, answer())
        users = "starting"
        assertEquals("it answers something else", 502 to false, answer())
        users = "[]"
        assertEquals("it has no user", 503 to true, answer())
        users = home
        assertEquals(200 to false, answer())
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
