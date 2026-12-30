package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.cli.serve.KaraokeHidden
import com.dewijones92.totum.cli.serve.cast.CastFixtures
import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.cast.StreamRelay
import com.dewijones92.totum.cli.serve.cast.fetch
import com.dewijones92.totum.cli.serve.logLine
import com.dewijones92.totum.cli.serve.relay.BreakingHost
import com.dewijones92.totum.cli.serve.relay.OrdinarySounds
import com.dewijones92.totum.cli.serve.relay.SourceFetch
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.tv.FarTvSource
import com.dewijones92.totum.cli.serve.tv.FarTvs
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.targets.KaraokePageAsk
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.data.targets.asTold
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.SendingText
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.PatientUpstream
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Dns
import okhttp3.Headers.Companion.headersOf
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.concurrent.thread

/** The real routes, deck and look-up with a made-up page of made-up songs, and a stand-in for the device's player. */
class KaraokeOnThePisDevicesTest {

    private val logged = CopyOnWriteArrayList<String>()
    private val sinkBefore = Diag.sink
    private val dir = Files.createTempDirectory("karaoke-decks").toFile()
    private val rigs = mutableListOf<Rig>()

    private var status = 200
    private var goneFrom: String? = null
    private var pageThereInstead: String? = null
    private var filmIsAt: String? = null
    private var soundOfTheFilm: ByteArray? = null
    private val filmMayCome = CountDownLatch(1)
    private var filmWaitsAt: String? = null
    private val page = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                if (request.url.host == filmWaitsAt && path.endsWith(".mp4")) filmMayCome.await(20, TimeUnit.SECONDS)
                return if (request.url.host == goneFrom) gone() else answer(path, request.headers["Range"])
            }
        }
    }
    private val address by lazy { "http://$HOST:${page.port}/sing" }
    private val findsThePage = OkHttpClient.Builder().dns(
        object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = listOf(InetAddress.getLoopbackAddress())
        },
    ).build()

    init {
        Diag.sink = Diag.Sink { _, tag, message, error -> logged += logLine(tag, message, error) }
        page.start()
    }

    @After
    fun stop() {
        rigs.forEach { it.stop() }
        page.close()
        Diag.sink = sinkBefore
    }

    private fun gone() = pageThereInstead?.let { MockResponse(body = it) } ?: MockResponse(code = 404)

    private fun answer(path: String, range: String?): MockResponse = when {
        status != 200 -> MockResponse(code = status)
        path == "/sing/songs/index.json" -> MockResponse(body = INDEX)
        path.endsWith(".json") -> MockResponse(body = SONG)
        filmIsAt != null -> MockResponse(code = 302, headers = headersOf("Location", filmIsAt.orEmpty()))
        else -> soundOfTheFilm?.let { sent(it, range) } ?: MockResponse(body = "sound and picture")
    }

    private fun sent(bytes: ByteArray, range: String?): MockResponse {
        val asked = BreakingHost.Asked("", listOfNotNull(range?.let { "range" to it }).toMap(), nth = 1)
        val file = BreakingHost.file(bytes, asked)
        val answer = MockResponse.Builder().code(file.status).body(Buffer().write(file.body))
        file.headers.forEach { (name, value) -> answer.setHeader(name, value) }
        return answer.build()
    }

    /** The Pi's side from one start to the next. What it saved is in [dir]. */
    private inner class Rig(
        kind: TargetKind = TargetKind.TV,
        mayReach: (InetAddress) -> Boolean = { true },
        source: TargetSource? = null,
    ) {
        val player = RecordingPlayer()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val songs = KaraokeSongs(findsThePage, mayReach)
        private val decks = TargetDecks(
            dir,
            scope,
            TargetStreams({ item, _ -> "https://sound/${item.item.id.value}" }, null, karaoke = songs),
            listOf(
                source ?: TargetSource {
                    listOf(FoundTarget(Target("tv", "TV", kind)) { TargetKit(player, ConnectingLink()) })
                },
            ),
            plays = PlayJournalKeeper.open(File(dir, "plays.jsonl")),
        )
        private val routes = TargetRoutes(decks, karaoke = songs)
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                exchange.use { routes.handle(it, it.requestMethod, it.requestURI.path.trimEnd('/')) }
            }
            start()
        }
        private val http = OkHttpClient.Builder().readTimeout(70, TimeUnit.SECONDS).build()

        init {
            rigs += this
        }

        fun stop() {
            server.stop(0)
            scope.cancel()
        }

        fun call(method: String, path: String, body: String? = null): Pair<Int, String> {
            val request = Request.Builder().url("http://127.0.0.1:${server.address.port}$path")
                .method(method, body?.toRequestBody("application/json".toMediaType()))
                .build()
            return http.newCall(request).execute().use { it.code to it.body.string() }
        }

        fun send(items: List<BackupItem>, ask: KaraokePageAsk?): Pair<Int, String> {
            val request = TargetQueueRequest(items, QueueMode.REPLACE).asTold(ask)
            return call(
                "POST",
                "/targets/queue?id=tv",
                TargetsJson.encodeToString(TargetQueueRequest.serializer(), request),
            )
        }

        fun play(ask: KaraokePageAsk? = KaraokePageAsk(address)): TargetState = stateOf(send(listOf(song), ask))

        fun control(control: TargetControl): TargetState = stateOf(
            call(
                "POST",
                "/targets/control?id=tv",
                TargetsJson.encodeToString(TargetControl.serializer(), control),
            ),
        )

        fun list(): String = call("GET", "/targets").second

        private fun stateOf(answer: Pair<Int, String>): TargetState {
            assertEquals(answer.second, 200, answer.first)
            return TargetsJson.decodeFromString(TargetState.serializer(), answer.second)
        }
    }

    private val song: BackupItem = PlayableItem(
        MediaItem(
            KaraokeIds.id(TIN_BOAT),
            KaraokeIds.SOURCE,
            "錫船 · Tin boat",
            publishedAt = null,
            duration = null,
            author = "無名 · Nobody",
            contentKind = MediaContentKind.MUSIC,
        ),
        PlayHandle.Karaoke(TIN_BOAT),
    ).toBackup()

    private fun assertTellsNothing(where: String, text: String, hidden: List<String> = PRIVATE) =
        hidden.forEach { assertFalse("$where has $it: $text", text.contains(it, ignoreCase = true)) }

    private fun assertTheLogTellsNothing() {
        assertTrue("nothing about a song was logged", logged.any { "karaoke:" in it })
        logged.forEach { assertTellsNothing("the log", it) }
    }

    @Test
    fun `a TV gets the film and a speaker the sound, each from the page's files of today`() {
        val tv = Rig()
        val state = tv.play()
        tv.stop()
        val speaker = Rig(TargetKind.SPEAKER)
        speaker.play()

        assertTrue(state.playing)
        assertEquals("$address/songs/r7/media/with.mp4", tv.player.requests.single().url)
        assertEquals("$address/songs/r7/media/with.mp3", speaker.player.requests.single().url)
        listOf(tv, speaker).forEach { assertTrue(KaraokeHidden.isFile(it.player.requests.single().url)) }
    }

    @Test
    fun `the singer is left out when the phone says so, also for a song that was sent before`() {
        val rig = Rig()
        rig.play(KaraokePageAsk(address, singer = false))
        rig.control(TargetControl(TargetAction.JUMP, index = 0, karaoke = KaraokePageAsk(address, singer = true)))

        assertEquals(listOf("without.mp4", "with.mp4"), rig.player.requests.map { it.url.substringAfterLast('/') })
    }

    @Test
    fun `the same page with a slash more is the same page, so its singer is left out from the next start`() {
        val rig = Rig()
        rig.play(KaraokePageAsk(address, singer = true))
        rig.control(TargetControl(TargetAction.JUMP, index = 0, karaoke = KaraokePageAsk("$address/", singer = false)))

        assertEquals(listOf("with.mp4", "without.mp4"), rig.player.requests.map { it.url.substringAfterLast('/') })
    }

    @Test
    fun `a page whose name has no dot is refused as one at home, and takes no word out of anything else`() {
        val sending = SendingText.write(Sending(to = Receiver("TV", SendWay.DLNA)))
        assertTrue(sending, "\"to\"" in sending)

        val (code, text) = Rig().send(listOf(song), KaraokePageAsk("http://to/"))

        assertEquals(422, code)
        assertTrue(text, "🏠 the karaoke page is on the home network" in text)
        assertEquals(sending, KaraokeHidden.hide(sending))
    }

    @Test
    fun `play, jump, a failure and the end leave neither the song nor its page in the log, an answer or a file`() {
        val rig = Rig()
        rig.send(listOf(song, podcastItem("a")), KaraokePageAsk(address))
        rig.control(TargetControl(TargetAction.JUMP, index = 1))
        rig.control(TargetControl(TargetAction.SEEK, positionMs = 5_000))
        rig.control(TargetControl(TargetAction.JUMP, index = 0))
        val url = rig.player.requests.last().url
        rig.player.failure = "Failed to open $url for karaoke:tin-boat"
        rig.player.onEnded(true)
        waitFor("the failure") { logged.any { "Failed to open" in it } }
        val answers = rig.list()
        val state = TargetsJson.decodeFromString(TargetsAnswer.serializer(), answers).targets.single()
        rig.control(TargetControl(TargetAction.STOP))

        assertTheLogTellsNothing()
        assertTellsNothing("an answer", answers, NAMES_AND_PAGE)
        assertTellsNothing("the problem", "${state.problem} ${state.trouble?.reason}")
        val saved = dir.walk().filter(File::isFile).toList()
        assertTrue("nothing was saved", saved.isNotEmpty())
        saved.forEach {
            assertTellsNothing(it.name, it.readText(), NAMES_AND_PAGE)
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(it.toPath())))
        }
    }

    @Test
    fun `a far TV gets a song from the Pi's own address, and the log and the list of far TVs do not have it`() {
        soundOfTheFilm = CastFixtures().tone("song.wav", SECONDS).readBytes()
        val port = TestPorts.free()
        val streams = PiStreams(
            ProcessedSound(weights = { null }),
            "http://pi:$port",
            port,
            StreamRelay(ordinary = OrdinarySounds(SourceFetch({ true }, client = findsThePage))),
            upstream = { url, range -> PatientUpstream().get(url.replace(HOST, "127.0.0.1"), range) },
        )
        val known = File(dir, "far-tvs.json")
        val tvs = FarTvs(known, pollWaitMs = 0)
        fun says(call: String, what: String): String =
            String((tvs.link.replyToGuest("tv", call, what, "tv") as HttpReply.Bytes).body)
        says("hello", "name=Attic&tab=t1")
        tvs.letIn("tv", "ab12", isMine = true)
        val rig = Rig(source = FarTvSource(tvs, streams))

        rig.send(listOf(song.copy(durationMs = SECONDS * 1_000L)), KaraokePageAsk(address))
        var told = ""
        waitFor("the song") { says("poll", "tab=t1&after=0").also { told = it }.contains("\"do\":\"load\"") }
        val path = requireNotNull(Regex("\"url\":\"(/c/[^\"]+)/[^/\"]+\"").find(told)) { told }.groupValues[1]
        val piece = fetch("http://127.0.0.1:$port$path/audio/0.m4s")
        rig.control(TargetControl(TargetAction.STOP))

        assertEquals("$logged", 200, piece.status)
        assertEquals("moof", String(piece.body, 4, 4))
        assertTellsNothing("what the TV is told", told)
        assertTrue("the TV is not in it", "Attic" in known.readText())
        assertTellsNothing(known.name, known.readText())
        assertTheLogTellsNothing()
    }

    @Test
    fun `a page that does not answer, one that is gone and one with a wrong certificate are told by their kind`() {
        val silent = Rig().play(KaraokePageAsk("http://$HOST:1/sing"))
        status = 404
        val gone = Rig().play()
        status = 200
        val stranger = MockWebServer().apply {
            useHttps(madeUpCertificate().socketFactory)
            start()
        }
        val wrong = stranger.use { Rig().play(KaraokePageAsk("https://$HOST:${it.port}/sing")) }

        assertEquals("the karaoke page does not answer", silent.trouble?.reason)
        assertEquals("the karaoke page is not at its address", gone.trouble?.reason)
        assertEquals("the karaoke page does not answer", wrong.trouble?.reason)
        listOf("kind=ConnectException", "http=404", "kind=SSLHandshakeException").forEach { kind ->
            assertTrue("$kind was not logged: $logged", logged.any { kind in it })
        }
        assertTheLogTellsNothing()
    }

    @Test
    fun `a page on the home network is refused with a sentence before anything is asked of it`() {
        val rig = Rig(mayReach = { false })

        val (code, text) = rig.send(listOf(song), KaraokePageAsk(address))

        assertEquals(422, code)
        assertTrue(text, "🏠 the karaoke page is on the home network" in text)
        assertTrue(rig.player.requests.isEmpty())
        assertEquals(0, page.requestCount)
    }

    @Test
    fun `a film that the page sends on to a name without a dot is refused as one at home`() {
        filmIsAt = "http://boathouse/with.mp4"
        val rig = Rig()

        val state = rig.play()

        assertTrue("${state.trouble}", "on the home network" in state.trouble?.reason.orEmpty())
        assertTrue(rig.player.requests.isEmpty())
        assertTheLogTellsNothing()
        (logged + rig.list()).forEach { assertTellsNothing("the log or an answer", it, listOf("boathouse")) }
    }

    @Test
    fun `after a new start the Pi has forgotten the page, and a phone that names it again gets the song`() {
        Rig().also { it.play() }.stop()
        val rig = Rig()

        val forgotten = rig.control(TargetControl(TargetAction.JUMP, index = 0))
        val reason = forgotten.trouble?.reason.orEmpty()
        rig.control(TargetControl(TargetAction.JUMP, index = 0, karaoke = KaraokePageAsk(address)))

        assertTrue("reason=$reason", "does not know the karaoke page" in reason)
        assertEquals("$address/songs/r7/media/with.mp4", rig.player.requests.single().url)
    }

    @Test
    fun `a queued song stays with its page, and follows it when that is gone and a phone named another`() {
        val rig = Rig()
        val moved = "http://moved.$HOST:${page.port}/sing"
        rig.play()
        rig.control(TargetControl(TargetAction.JUMP, index = 0, karaoke = KaraokePageAsk(moved)))
        goneFrom = HOST
        rig.control(TargetControl(TargetAction.JUMP, index = 0))

        val asked = rig.player.requests.map { it.url.substringBefore("/songs/") }
        assertEquals(listOf(address, address, moved), asked)
        assertTheLogTellsNothing()
    }

    @Test
    fun `a page that moved is followed also when its old address shows an ordinary web page`() {
        val rig = Rig()
        val moved = "http://moved.$HOST:${page.port}/sing"
        rig.play()
        goneFrom = HOST
        pageThereInstead = "<html>This name is for sale</html>"
        rig.control(TargetControl(TargetAction.JUMP, index = 0, karaoke = KaraokePageAsk(moved)))

        assertEquals("$moved/songs/r7/media/with.mp4", rig.player.requests.last().url)
    }

    @Test
    fun `a song stays with its own page while the choice of the singer is always the one named last`() {
        val rig = Rig()
        val other = "http://other.$HOST:${page.port}/sing"
        rig.play()
        rig.control(TargetControl(TargetAction.JUMP, index = 0, karaoke = KaraokePageAsk(other, singer = false)))

        assertEquals("$address/songs/r7/media/without.mp4", rig.player.requests.last().url)
    }

    @Test
    fun `a song goes over to another page only once a file of that page may play`() {
        val rig = Rig()
        val other = "http://other.$HOST:${page.port}/sing"
        rig.play()
        goneFrom = HOST
        filmIsAt = "http://boathouse/with.mp4"
        rig.control(TargetControl(TargetAction.JUMP, index = 0, karaoke = KaraokePageAsk(other)))
        goneFrom = null
        filmIsAt = null
        rig.control(TargetControl(TargetAction.JUMP, index = 0))

        assertEquals(List(2) { "$address/songs/r7/media/with.mp4" }, rig.player.requests.map { it.url })
    }

    @Test
    fun `a slow answer of the page before does not take a song back from the page it was sent with since`() {
        val rig = Rig()
        val other = "http://other.$HOST:${page.port}/sing"
        filmWaitsAt = HOST
        val slow = thread { rig.play() }
        waitFor("the look-up on the first page") { page.requestCount > 2 }
        rig.play(KaraokePageAsk(other))
        filmMayCome.countDown()
        slow.join(TimeUnit.SECONDS.toMillis(20))
        rig.control(TargetControl(TargetAction.JUMP, index = 0, karaoke = KaraokePageAsk("http://third.$HOST:1/sing")))

        assertEquals("$other/songs/r7/media/with.mp4", rig.player.requests.last().url)
    }

    @Test
    fun `the Pi says that it can play karaoke, and tells no phone which page it was given`() {
        val rig = Rig()
        rig.play()

        val answer = rig.list()

        assertTrue(answer, "\"karaoke\":true" in answer)
        assertTrue(TargetsJson.decodeFromString(TargetsAnswer.serializer(), answer).karaoke)
        assertTellsNothing("the list", answer, listOf(HOST))
        assertTrue(answer, "karaoke:tin-boat" in answer)
    }

    @Test
    fun `a request that cannot be read is not written down when it is about karaoke`() {
        val (code, _) = Rig().call(
            "POST",
            "/targets/queue?id=tv",
            """{"items":"karaoke:tin-boat","karaoke":{"address":"https://never-seen.example/sing"}}""",
        )

        assertEquals(400, code)
        assertTrue(logged.any { "unreadable /targets/queue about karaoke" in it })
        logged.forEach { assertTellsNothing("the log", it, PRIVATE + "never-seen") }
    }

    @Test
    fun `a request that cannot be read is not written down when its karaoke is in escapes, or when it is no JSON`() {
        val rig = Rig()
        val about = """"k\u0061raoke":{"address":"https://never-seen.example/sing"}"""
        rig.call("POST", "/targets/queue?id=tv", """{"items":"k\u0061raoke:tin-boat",$about}""")
        rig.call("POST", "/targets/queue?id=tv", """{"items":["k\u0061raoke:tin-boat"],$about""")
        rig.call("POST", "/targets/queue?id=tv", """{"items":"a podcast"}""")

        assertTrue("$logged", logged.any { "unreadable /targets/queue about karaoke" in it })
        assertTrue("$logged", logged.any { "unreadable /targets/queue that is no JSON" in it })
        assertTrue("$logged", logged.any { """unreadable /targets/queue: {"items":"a podcast"}""" in it })
        logged.forEach { assertTellsNothing("the log", it, PRIVATE + "never-seen") }
    }

    private fun waitFor(what: String, isThere: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!isThere()) {
            assertTrue("$what never came: $logged", System.nanoTime() < until)
            Thread.sleep(20)
        }
    }

    /** One that nobody vouches for, made by the JDK's own tool. */
    private fun madeUpCertificate(): SSLContext {
        val file = File(dir.parentFile, "made-up-${System.nanoTime()}.p12")
        val word = "made-up-word"
        val made = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "page",
            "-keyalg", "EC", "-dname", "CN=elsewhere.example", "-storetype", "PKCS12",
            "-keystore", file.path, "-storepass", word,
        ).redirectErrorStream(true).start()
        val said = made.inputStream.bufferedReader().readText()
        assertEquals(said, 0, made.waitFor())
        val keys = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, word.toCharArray()) } }
        file.delete()
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        managers.init(keys, word.toCharArray())
        return SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
    }

    private companion object {
        const val HOST = "songs.example"
        const val SECONDS = 9
        val TIN_BOAT = requireNotNull(KaraokeSongId.parse("tin-boat"))
        val NAMES_AND_PAGE = listOf("Tin boat", "錫船", "Nobody", "無名", HOST)
        val PRIVATE = NAMES_AND_PAGE + "tin-boat"

        const val INDEX = """{"format":1,"songs":[{"id":"tin-boat","title":{"zh":"錫船","en":"Tin boat"},
            "credit":{"zh":"無名","en":"Nobody"},"seconds":60,"picture":"r7/tin-boat.jpg","data":"r7/tin-boat.json"}]}"""

        val SONG = """{"format":1,"id":"tin-boat","files":[
            ${file("film", "video/mp4", "withSinger", "with.mp4")},
            ${file("film", "video/mp4", "withoutSinger", "without.mp4")},
            ${file("sound", "audio/mpeg", "withSinger", "with.mp3")},
            ${file("sound", "audio/mpeg", "withoutSinger", "without.mp3")}]}"""

        fun file(kind: String, type: String, content: String, name: String) =
            """{"address":"media/$name","bytes":9,"type":"$type","seconds":60,"kind":"$kind","content":"$content",
                "speed":"normal","key":"original"}"""
    }
}
