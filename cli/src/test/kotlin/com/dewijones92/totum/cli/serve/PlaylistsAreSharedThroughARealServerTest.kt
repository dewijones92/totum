package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.common.BotBackOff
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.data.ask.AskAnswer
import com.dewijones92.totum.data.ask.AskRequest
import com.dewijones92.totum.data.ask.VetAnswer
import com.dewijones92.totum.data.ask.VetRequest
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomeJobsClient
import com.dewijones92.totum.data.playlist.SharingTestDevice
import com.dewijones92.totum.data.playlist.SharingTestDevice.Companion.episode
import com.dewijones92.totum.data.playlist.addAll
import com.dewijones92.totum.data.playlist.shared.PlaylistSyncClient
import com.dewijones92.totum.data.playlist.shared.SharedPlaylistBook
import com.dewijones92.totum.data.playlist.shared.SharingSign
import com.dewijones92.totum.polite.Politeness
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest

/** Phones and tablets, the client the app uses, HTTP, the server as it runs on the Pi, and its file. */
class PlaylistsAreSharedThroughARealServerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private var clock = System.currentTimeMillis()
    private val file by lazy { File(tmp.root, "playlists/shared.json") }
    private var pi: Pi? = null
    private var guard: Guard? = null

    private val noBrain = object : Brain {
        override suspend fun suggest(request: AskRequest) = AskAnswer(emptyList())
        override suspend fun vet(request: VetRequest) = VetAnswer(emptyList())
    }

    private inner class Pi(port: Int = 0) {
        val scope = OwnedScope()
        val kept = SharedPlaylistsFile(file, { clock })
        private val home = HomeDownloads(
            dataDir = tmp.newFolder(),
            downloadDir = tmp.newFolder(),
            scope = scope,
            freeFloorBytes = 0,
            polite = Politeness(PoliteGate(maxInFlight = 4, perSecond = 1_000.0, burst = 1_000), BotBackOff()),
            transport = Interceptor { throw IOException("this test fetches nothing: ${it.request().url}") },
        ).also { it.playlistsNumber = kept::number }
        private val server = AskServer(noBrain, scope, HomeRoutes(home), listOf(PlaylistRoutes(kept))).start(port)
        val port: Int = server.address.port

        fun stop() {
            server.stop(0)
            scope.shutDown()
        }
    }

    private fun started() = Pi().also { pi = it }

    private fun restarted(change: () -> Unit = {}) {
        val before = checkNotNull(pi)
        before.stop()
        change()
        pi = Pi(before.port)
    }

    private fun device(word: String, port: Int, token: String = "a-device-token") = SharingTestDevice(
        word,
        PlaylistSyncClient(OkHttpClient(), "http://localhost:$port", { token }),
        clock = { clock },
    )

    private suspend fun SharingTestDevice.has(name: String, vararg ids: String) =
        store.create(name).also { store.addAll(it, name, ids.map(::episode)) }

    @After
    fun stop() {
        guard?.stop()
        pi?.stop()
    }

    @Test
    fun `three devices share, over a restart, a deleted list and an older file on the Pi`() = runBlocking {
        val port = started().port
        val phone = device("phone", port)
        val tablet = device("tablet", port)
        val list = phone.has("Road trip", "a", "b")
        tablet.has("Road trip", "b", "c")
        listOf(phone, tablet, phone).forEach { it.sync() }
        assertEquals(mapOf("Road trip" to listOf("a", "b", "c")), phone.shows())
        assertEquals(phone.shows(), tablet.shows())

        phone.store.addItem(list, episode("offline"))
        restarted()
        listOf(phone, tablet).forEach { it.sync() }
        assertEquals(listOf("a", "b", "c", "offline"), tablet.shows()["Road trip"])

        val older = file.readText()
        phone.store.addItem(list, episode("after the copy"))
        phone.has("Gone", "x")
        phone.sync()
        val gone = phone.list("Gone")
        phone.store.delete(gone)
        listOf(phone, tablet).forEach { it.sync() }
        assertEquals("Gone", tablet.sharing.recentlyDeleted.first().single().name)
        tablet.sharing.bringBack(gone.value)
        listOf(tablet, phone).forEach { it.sync() }
        assertEquals(listOf("x"), phone.shows()["Gone"])

        restarted { file.writeText(older) }
        val third = device("phone", port)
        repeat(2) { listOf(phone, tablet, third).forEach { it.sync() } }
        val all = mapOf("Road trip" to listOf("a", "b", "c", "offline", "after the copy"), "Gone" to listOf("x"))
        listOf(phone, tablet, third).forEach { assertEquals(all, it.shows()) }
    }

    @Test
    fun `a removal is kept for thirty days, and a file that cannot be read makes the devices join again`() =
        runBlocking {
            val port = started().port
            val phone = device("phone", port)
            val tablet = device("tablet", port)
            phone.has("Mix", "a")
            phone.has("Gone", "x")
            listOf(phone, tablet).forEach { it.sync() }
            phone.store.delete(phone.list("Gone"))
            phone.sync()
            clock += SharedPlaylistBook.KEEP_MS + 1
            phone.has("Later", "l")
            listOf(phone, tablet).forEach { it.sync() }
            assertEquals(setOf("Mix", "Later"), tablet.shows().keys)
            val copies = file.parentFile.listFiles { kept: File -> kept.name.startsWith("before-") }
            assertEquals("one for each day with a change", 2, copies?.size)

            restarted { file.writeText("{ half a file") }
            repeat(2) { listOf(phone, tablet).forEach { it.sync() } }
            assertEquals(mapOf("Mix" to listOf("a"), "Later" to listOf("l")), phone.shows())
            assertEquals(phone.shows(), tablet.shows())
            assertTrue(file.parentFile.listFiles().orEmpty().any { "half a file" in it.readText() })
        }

    @Test
    fun `the jobs answer carries the number, and an ask that makes no sense is refused`() = runBlocking {
        val port = started().port
        val phone = device("phone", port)
        phone.has("Mix", "a")
        phone.sync()
        val jobs = HomeJobsClient(OkHttpClient(), "http://localhost:$port", { "a-device-token" }).jobs()
        assertEquals(phone.notes.state().number, (jobs as HomeAnswer.Ok).value.playlists)

        assertEquals(400, raw(port, "POST", "not json", token = null))
        assertEquals(404, raw(port, "GET", "", token = null))
    }

    @Test
    fun `behind the real token check only a signed-in device is heard`() = runBlocking {
        val open = started()
        val token = "f".repeat(64)
        val port = Guard(open.port, token).also { guard = it }.port
        val phone = device("phone", port, token)
        val stranger = device("phone", port, "not-a-token")
        phone.has("Mix", "a")
        stranger.has("Mine", "s")
        listOf(phone, stranger).forEach { it.sync() }

        assertTrue("${phone.sharing.sign.first()}", phone.sharing.sign.first() is SharingSign.Same)
        assertEquals(SharingSign.NotSignedIn, stranger.sharing.sign.first())
        assertFalse(file.readText().contains("Mine"))
        assertEquals(401, raw(port, "POST", "{}", token = null))
        assertEquals("a token in a link is not one", 401, raw(port, "POST", "{}", token = null, "?totumToken=$token"))
    }

    private fun raw(port: Int, method: String, body: String, token: String?, query: String = ""): Int {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port${PlaylistSyncClient.PATH}$query"))
            .method(method, HttpRequest.BodyPublishers.ofString(body))
        token?.let { request.header(HomeServerAuth.HEADER, it) }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode()
    }

    /** `totum-auth` itself, asked before each request as nginx does on the Pi. */
    private inner class Guard(private val behind: Int, token: String) {
        private val data = tmp.newFolder()
        private val authPort = TestPorts.free()
        private val http = HttpClient.newHttpClient()
        private val auth: Process
        private val front: HttpServer
        val port: Int

        init {
            val hash = MessageDigest.getInstance("SHA-256").digest(token.toByteArray())
                .joinToString("") { "%02x".format(it) }
            val now = System.currentTimeMillis() / 1000
            File(data, "devices.json")
                .writeText("""[{"id":"d1","name":"Phone","hash":"$hash","created":$now,"lastUsed":$now}]""")
            auth = ProcessBuilder("python3", File("../server/totum-auth/server.py").path)
                .redirectErrorStream(true).redirectOutput(File(data, "log.txt"))
                .apply { environment().putAll(mapOf("DATA" to data.path, "PORT" to "$authPort")) }
                .start()
            waitForIt()
            front = HttpServer.create(InetSocketAddress(0), 0).apply {
                createContext("/", ::pass)
                start()
            }
            port = front.address.port
        }

        private fun waitForIt() {
            repeat(TRIES) {
                if (runCatching { check(null, "/") }.isSuccess) return
                Thread.sleep(TRY_AGAIN_MS)
            }
            error("totum-auth did not start: ${File(data, "log.txt").readText()}")
        }

        private fun check(token: String?, uri: String): Int {
            val ask = HttpRequest.newBuilder(URI("http://localhost:$authPort/check")).header("X-Original-URI", uri)
            token?.let { ask.header(HomeServerAuth.HEADER, it) }
            return http.send(ask.build(), HttpResponse.BodyHandlers.discarding()).statusCode()
        }

        private fun pass(exchange: HttpExchange) {
            val uri = exchange.requestURI.toString()
            val allowed = check(exchange.requestHeaders.getFirst(HomeServerAuth.HEADER), uri)
            if (allowed != ALLOWED) return exchange.reply(allowed, "")
            val body = exchange.requestBody.readBytes()
            val on = HttpRequest.newBuilder(URI("http://localhost:$behind$uri"))
                .method(exchange.requestMethod, HttpRequest.BodyPublishers.ofByteArray(body))
            val answer = http.send(on.build(), HttpResponse.BodyHandlers.ofString())
            exchange.reply(answer.statusCode(), answer.body())
        }

        fun stop() {
            front.stop(0)
            auth.destroyForcibly().waitFor()
        }
    }

    private companion object {
        const val ALLOWED = 204
        const val TRIES = 100
        const val TRY_AGAIN_MS = 100L
    }
}
