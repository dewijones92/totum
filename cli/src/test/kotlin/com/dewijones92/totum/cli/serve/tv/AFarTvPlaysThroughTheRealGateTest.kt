package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.cli.serve.AskServer
import com.dewijones92.totum.cli.serve.Brain
import com.dewijones92.totum.cli.serve.cast.CastFixtures
import com.dewijones92.totum.cli.serve.cast.FakeOrigin
import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.TargetDecks
import com.dewijones92.totum.cli.serve.targets.TargetSounds
import com.dewijones92.totum.cli.serve.targets.podcastItem
import com.dewijones92.totum.cli.serve.targets.youtubeItem
import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.cli.testsupport.RealGate
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.ask.AskAnswer
import com.dewijones92.totum.data.ask.AskRequest
import com.dewijones92.totum.data.ask.VetAnswer
import com.dewijones92.totum.data.ask.VetRequest
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.LocalManifests
import com.dewijones92.totum.playback.cast.control.CanPlay
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvStay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Collections
import kotlin.concurrent.thread

/** A made-up TV that calls as a real one does, the real `totum-auth`, the server as it runs on the Pi, and sound. */
class AFarTvPlaysThroughTheRealGateTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Volatile private var ahead = 0L
    private val clock = { System.currentTimeMillis() + ahead }
    private val phone = "e".repeat(64)
    private val scope = OwnedScope()
    private val fixtures = CastFixtures()
    private val tones = listOf("one", "two").associateWith { fixtures.tone("$it.wav", 3) }
    private val film by lazy { fixtures.film("reel.mp4", "libx264") }
    private val castPort = TestPorts.free()
    private val streams = PiStreams(ProcessedSound(weights = { null }), "http://pi:$castPort", castPort)
    private val tvs by lazy { FarTvs(File(tmp.root, "far-tvs.json"), clock, pollWaitMs = 500) }
    private val queues by lazy { tmp.newFolder() }
    private val gateKeeps by lazy { tmp.newFolder() }
    private var lookEveryMs = 300L
    private val site = FakeOrigin(emptyMap())
    private val live by lazy {
        val pieces = "http://127.0.0.1:${site.port}/live-0?host=googlevideo.com&amp;sq=${'$'}Number${'$'}"
        LocalManifests.publish(
            "far-live",
            """<MPD type="dynamic"><Period><AdaptationSet><Representation id="1"><SegmentTemplate media="$pieces"/>""" +
                "</Representation></AdaptationSet></Period></MPD>",
        ).value
    }
    private val decks by lazy {
        val sounds = TargetSounds { item, _ ->
            when (val id = item.item.id.value) {
                "live" -> live
                "film" -> film.path
                "list", "list-at-the-end" -> "http://127.0.0.1:${site.port}/$id.m3u8"
                else -> tones[id]?.path
            }
        }
        TargetDecks(queues, scope, sounds, listOf(FarTvSource(tvs, streams)), clock = clock)
    }
    private val gate: RealGate by lazy { RealGate(gateKeeps, phone, cutsOff = "/fetch") { pi.address.port } }
    private val door = TvDoor()
    private val pi by lazy {
        val standing = TotumAuthStanding(gate.auths)
        val routes = scope.farTvRoutes(tvs, decks, streams, standing, door, lookEveryMs)
        AskServer(NoBrain, scope, more = listOf(routes)).start(0)
    }
    private val http = HttpClient.newHttpClient()

    @After
    fun tidy() {
        gate.stop()
        pi.stop(0)
        site.close()
        scope.shutDown()
    }

    private class Got(val status: Int, val body: ByteArray) {
        val text: String get() = body.toString(Charsets.UTF_8)
    }

    private fun call(path: String, token: String?, said: String? = null, port: Int = gate.port): Got {
        val ask = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
        token?.let { ask.header(HomeServerAuth.HEADER, it) }
        said?.let { ask.POST(HttpRequest.BodyPublishers.ofString(it)) }
        val answer = http.send(ask.build(), HttpResponse.BodyHandlers.ofByteArray())
        return Got(answer.statusCode(), answer.body())
    }

    private fun letIn(id: String): String {
        val answer = call("/auth/tv", phone, "id=$id&name=Attic")
        assertEquals(answer.text, 200, answer.status)
        return Json.parseToJsonElement(answer.text).jsonObject.getValue("token").jsonPrimitive.content
    }

    private inner class MadeUpTv(val id: String = TV) {
        val token = letIn(id)
        private var heardUpTo = 0L

        fun say(what: String, said: String = "x=1"): Got = call("/fetch/tv/$id/screen/$what", token, said)

        fun hello(plays: String = "") {
            val said = "name=Attic&tab=t1&plays=${URLEncoder.encode(plays, "UTF-8")}"
            assertEquals(200, say("hello", said).status)
        }

        fun fetch(path: String): Got = call("/fetch/tv/$id$path", token)

        fun nextCommand(wanted: String): JsonObject {
            repeat(TRIES) {
                val heard = Json.parseToJsonElement(say("poll", "tab=t1&after=$heardUpTo").text).jsonArray
                heard.map { it.jsonObject }.forEach {
                    heardUpTo = it.getValue("n").jsonPrimitive.long
                    val command = it.getValue("command").jsonObject
                    if (command.getValue("do").jsonPrimitive.content == wanted) return command
                }
            }
            error("it was never told to $wanted")
        }

        fun reports(load: JsonObject, atMs: Long, more: String = "playing=1") {
            val number = load.getValue("load").jsonPrimitive.long
            assertEquals(200, say("state", "tab=t1&load=$number&pos=$atMs&$more").status)
        }
    }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    private suspend fun deck() = checkNotNull(decks.deck(TV)) { "the TV is no target" }

    private suspend fun eventually(what: String, isSo: (TargetState) -> Boolean): TargetState {
        repeat(TRIES * 2) {
            deck().state().takeIf(isSo)?.let { return it }
            Thread.sleep(TRY_AGAIN_MS)
        }
        error("never: $what; it is ${deck().state()}")
    }

    private fun MadeUpTv.fetchesItsSound(load: JsonObject) {
        val address = load.text("url")
        val list = fetch(address)
        assertEquals(address, 200, list.status)
        val folder = address.substringBeforeLast('/')
        assertEquals("ftyp", String(fetch("$folder/audio/init.mp4").body, 4, 4))
        assertEquals("moof", String(fetch("$folder/audio/0.m4s").body, 4, 4))
    }

    @Test
    fun `it plays its queue with no phone there, while its line drops in a song and between two`(): Unit = runBlocking {
        val tv = MadeUpTv()
        tv.hello()
        val listed = decks.all().single()
        assertEquals(TV, listed.target.id)
        assertEquals(TargetPower.ON, listed.power)

        val queue = TargetQueueRequest(listOf("one", "two").map(::podcastItem), QueueMode.REPLACE)
        deck().accept(queue)
        decks.startInBackground(deck())
        val first = tv.nextCommand("load")
        assertEquals("Blonk one", first.text("title"))
        tv.fetchesItsSound(first)
        tv.reports(first, atMs = 1_000)
        eventually("the first plays") { it.playing && !it.starting }

        ahead += 60_000
        val silent = deck().state()
        assertTrue("a minute of silence stops nothing: $silent", silent.playing && silent.problem == null)
        assertEquals(TargetPower.ASLEEP, silent.power)
        tv.reports(first, atMs = 2_000)
        assertEquals("one", deck().state().current?.item?.itemId)

        ahead += 60_000
        tv.hello()
        tv.reports(first, atMs = 3_000, more = "ended=1")
        val second = tv.nextCommand("load")
        assertEquals("Blonk two", second.text("title"))
        tv.fetchesItsSound(second)
        tv.reports(second, atMs = 500)
        assertNull(eventually("the second plays") { it.playing && it.at == 1 && !it.starting }.problem)

        tv.reports(second, atMs = 3_000, more = "ended=1")
        eventually("the queue is over") { !it.playing }
    }

    @Test
    fun `an item it cannot fetch is passed over with its reason, and the queue goes on`(): Unit = runBlocking {
        val tv = MadeUpTv()
        tv.hello()
        val items = listOf("one", "list", "two", "list-at-the-end").map(::podcastItem)
        deck().accept(TargetQueueRequest(items, QueueMode.REPLACE))
        decks.startInBackground(deck())
        val first = tv.nextCommand("load")
        tv.reports(first, atMs = 1_000)
        eventually("the first plays") { it.playing && !it.starting }

        tv.reports(first, atMs = 3_000, more = "ended=1")

        val next = tv.nextCommand("load")
        assertEquals("Blonk two", next.text("title"))
        tv.reports(next, atMs = 500)
        val state = eventually("the one after it plays") { it.playing && it.at == 2 && !it.starting }
        assertEquals("list", state.trouble?.itemId)
        assertEquals(FarTvControl.NOT_FROM_THE_PI, state.trouble?.reason)

        tv.reports(next, atMs = 3_000, more = "ended=1")
        val over = eventually("the queue is over") { !it.playing }
        assertEquals("list-at-the-end", over.trouble?.itemId)
    }

    @Test
    fun `a TV that says what it plays gets the file whole, or pieces when it cannot`(): Unit = runBlocking {
        val tv = MadeUpTv()
        tv.hello(plays = CanPlay().onTheWire())
        deck().accept(TargetQueueRequest(listOf(podcastItem("one")), QueueMode.REPLACE))
        decks.startInBackground(deck())

        val whole = tv.nextCommand("load")
        assertTrue(whole.text("url"), "/original." in whole.text("url"))
        assertEquals(tones.getValue("one").length(), tv.fetch(whole.text("url")).body.size.toLong())
        val refusal = TvFailure(TvFailure.Kind.SOUND, "pcm").onTheWire()
        tv.reports(whole, atMs = 0, more = "error=${URLEncoder.encode(refusal, "UTF-8")}")

        tv.fetchesItsSound(tv.nextCommand("load"))
    }

    @Test
    fun `a film gives its sound alone, and a person is told so until the next item`(): Unit = runBlocking {
        val tv = MadeUpTv()
        tv.hello()
        deck().accept(TargetQueueRequest(listOf(youtubeItem("film"), podcastItem("one")), QueueMode.REPLACE))
        decks.startInBackground(deck())

        val reel = tv.nextCommand("load")
        assertEquals("Pimmy film", reel.text("title"))
        tv.fetchesItsSound(reel)
        val sent = tv.fetch(reel.text("url")).text
        assertFalse(sent, "video/" in sent)
        tv.reports(reel, atMs = 1_000)
        assertEquals(FarTvControl.SOUND_ONLY, eventually("the film plays") { it.playing && !it.starting }.problem)

        tv.reports(reel, atMs = 4_000, more = "ended=1")
        val song = tv.nextCommand("load")
        tv.reports(song, atMs = 500)
        assertNull(eventually("the song plays") { it.playing && it.at == 1 && !it.starting }.problem)
    }

    @Test
    fun `its own remote asks the Pi, and a phone far away steers it`(): Unit = runBlocking {
        val tv = MadeUpTv()
        tv.hello()
        deck().accept(TargetQueueRequest(listOf(podcastItem("one")), QueueMode.REPLACE))
        decks.startInBackground(deck())
        val load = tv.nextCommand("load")
        tv.reports(load, atMs = 1_000)
        eventually("it plays") { it.playing && !it.starting }

        assertEquals(200, tv.say("do", "tab=t1&action=playpause").status)
        tv.nextCommand("pause")
        tv.reports(load, atMs = 1_200, more = "playing=0")
        eventually("the deck is paused") { !it.playing }

        deck().control(TargetControl(TargetAction.PLAY))
        tv.nextCommand("play")
    }

    @Test
    fun `it reaches nothing else, nor what another TV was given, whatever id it says`(): Unit = runBlocking {
        val tv = MadeUpTv()
        val other = MadeUpTv(OTHER)
        tv.hello()
        assertEquals(200, other.say("hello", "name=Porch&id=$TV&key=x").status)
        assertEquals(setOf(TV, OTHER), tvs.known().map { it.id }.toSet())

        deck().accept(TargetQueueRequest(listOf(podcastItem("one")), QueueMode.REPLACE))
        decks.startInBackground(deck())
        val given = tv.nextCommand("load").text("url")
        assertEquals(200, tv.fetch(given).status)
        assertEquals("what another TV was given", 404, other.fetch(given).status)
        assertEquals("the gate", 403, call("/fetch/tv/$TV/screen/hello", other.token, "x=1").status)
        assertEquals("the gate", 403, call("/fetch/health", tv.token).status)
        assertEquals("the gate", 401, call("/fetch/tv/$TV/screen/hello", "f".repeat(64), "x=1").status)

        val past = pi.address.port
        assertEquals("past the gate", 404, call("/tv/$TV/screen/queue", null, "x=1", past).status)
        assertEquals("past the gate", 404, call("/tv/$TV/screen/poll", null, port = past).status)
        assertEquals("past the gate", 404, call("/tv/$TV/ask", null, "x=1", past).status)
        assertEquals(413, tv.say("state", "x=" + "y".repeat(70_000)).status)
    }

    @Test
    fun `taking its token back takes the TV off the list, and it can be let in again`() {
        val tv = MadeUpTv()
        tv.hello()
        assertEquals(1, runBlocking { decks.all() }.size)

        assertEquals(204, call("/auth/revoke?id=$TV", phone, "x=1").status)

        assertEquals(401, tv.say("poll", "tab=t1&after=0").status)
        waitUntil("the TV is off the list") { tvs.known().isEmpty() && runBlocking { decks.all() }.isEmpty() }

        MadeUpTv().hello()
        assertEquals(1, runBlocking { decks.all() }.size)
    }

    @Test
    fun `a visit that ends while it plays stops it, and the next visit finds nothing of it`(): Unit = runBlocking {
        val tv = MadeUpTv()
        tv.hello()
        deck().accept(TargetQueueRequest(listOf("one", "two").map(::podcastItem), QueueMode.REPLACE))
        val playing = deck()
        decks.startInBackground(playing)
        val load = tv.nextCommand("load")
        tv.reports(load, atMs = 1_000)
        eventually("it plays") { it.playing && !it.starting }
        val saved = savedQueues().single()
        assertTrue(standsAt(gate.auths) is TvStay.Visit)

        val entry = File(gateKeeps, "tvs.json")
        val over = System.currentTimeMillis() / 1_000 - 1
        entry.writeTextReplacing(entry.readText().replace(Regex("\"until\": [0-9.]+"), "\"until\": $over"))

        assertEquals(401, tv.fetch(load.text("url")).status)
        waitUntil("it is off the list, and its queue is gone") { tvs.known().isEmpty() && !saved.exists() }
        assertEquals(false, playing.state().playing)

        MadeUpTv().hello()
        assertEquals(0, deck().state().entries.size)
    }

    private fun savedQueues() = queues.listFiles().orEmpty().filter { it.name.startsWith("target-$TV") }

    @Test
    fun `a visit right after a visit finds nothing of it, though the Pi did not look in between`(): Unit = runBlocking {
        lookEveryMs = 600_000
        MadeUpTv().hello()
        val first = deck()
        first.accept(TargetQueueRequest(listOf(podcastItem("one")), QueueMode.REPLACE))
        val saved = savedQueues().single()

        assertEquals(204, call("/auth/revoke?id=$TV", phone, "x=1").status)
        val next = MadeUpTv()
        next.hello()

        assertEquals(0, deck().state().entries.size)
        waitUntil("the first visit's queue is gone") { !saved.exists() }
        first.startPending()
        assertTrue("the first visit's deck cannot play to it", "\"load\"" !in next.say("poll", "tab=t1&after=0").text)
        assertEquals(emptyList<File>(), savedQueues())
    }

    @Test
    fun `a live stream plays, piece by piece, and the gate opens no other address that deep`(): Unit = runBlocking {
        val tv = MadeUpTv()
        tv.hello()
        deck().accept(TargetQueueRequest(listOf(podcastItem("live")), QueueMode.REPLACE))
        decks.startInBackground(deck())

        val address = tv.nextCommand("load").text("url")
        assertTrue(address, address.endsWith("/live.mpd"))
        val manifest = tv.fetch(address)
        assertTrue(manifest.text, "media=\"live/0/\$Number\$\"" in manifest.text)
        val folder = address.substringBeforeLast('/')
        assertEquals("segment-7", tv.fetch("$folder/live/0/7").text)
        assertEquals("the gate", 403, tv.fetch("$folder/live/0/7/1").status)
    }

    private fun standsAt(auths: String) = (TotumAuthStanding(auths).of(TV) as Standing.LetIn).stay

    private fun waitUntil(what: String, isSo: () -> Boolean) {
        repeat(TRIES * 2) {
            if (isSo()) return
            Thread.sleep(TRY_AGAIN_MS)
        }
        error("never: $what")
    }

    private object NoBrain : Brain {
        override suspend fun suggest(request: AskRequest) = AskAnswer(emptyList())
        override suspend fun vet(request: VetRequest) = VetAnswer(emptyList())
    }

    private companion object {
        const val TV = "tv-0a1b2c3d-1111-4222-8333-444455556666"
        const val OTHER = "tv-0a1b2c3d-1111-4222-8333-444455556667"
        const val TRIES = 60
        const val TRY_AGAIN_MS = 100L
    }
}

/** TVs that ask and then do not listen, on the server's real threads. */
class FarTvsThatHangTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = OwnedScope()
    private val tvs by lazy { FarTvs(File(tmp.root, "far-tvs.json"), pollWaitMs = LONG_MS) }
    private val door = TvDoor()
    private val takenBack = Collections.synchronizedSet(mutableSetOf<String>())
    private val watch by lazy {
        val standing = TvStanding { if (it in takenBack) Standing.Over else Standing.LetIn("m", TvStay.Mine) }
        val queues = object : TvQueues {
            override fun saved() = emptySet<String>()
            override fun end(keptAs: String, why: String) = Unit
        }
        TvWatch(tvs, door, standing, queues)
    }
    private val server by lazy {
        val noBrain = object : Brain {
            override suspend fun suggest(request: AskRequest) = AskAnswer(emptyList())
            override suspend fun vet(request: VetRequest) = VetAnswer(emptyList())
        }
        AskServer(noBrain, scope, more = listOf(TvRoutes(tvs, door, {}) { endless })).start(0)
    }
    private val endless = HttpReply.Stream(200, "audio/mpeg", null, emptyMap()) { Endless }
    private val sockets = mutableListOf<Socket>()

    @After
    fun tidy() {
        sockets.forEach { it.close() }
        server.stop(0)
        scope.shutDown()
    }

    private object Endless : InputStream() {
        override fun read(): Int = 0
        override fun read(into: ByteArray, from: Int, most: Int): Int = most
    }

    private fun asks(method: String, path: String, said: String = ""): Socket =
        Socket("127.0.0.1", server.address.port).also {
            sockets += it
            it.getOutputStream().write(
                "$method $path HTTP/1.1\r\nHost: x\r\nContent-Length: ${said.length}\r\n\r\n$said".toByteArray(),
            )
        }

    private fun hangs(tv: String) {
        assertEquals(200, (tvs.link.replyToGuest(tv, "hello", "name=$tv", tv) as HttpReply.Bytes).status)
        tvs.give(tv, "http://pi/c/$SESSION/a.mp3")
        repeat(ASKS_AGAIN) {
            asks("POST", "/tv/$tv/screen/poll", "after=0")
            asks("GET", "/tv/$tv/c/$SESSION/a.mp3")
        }
    }

    private fun waitUntil(what: String, isSo: () -> Boolean) {
        val until = System.currentTimeMillis() + PATIENCE_MS
        while (System.currentTimeMillis() < until) {
            if (isSo()) return
            Thread.sleep(50)
        }
        error("never: $what")
    }

    private fun aPhoneIsAnswered() {
        var answered = false
        val asked = thread {
            answered = URI("http://127.0.0.1:${server.address.port}/health").toURL().readText().contains("ok")
        }
        asked.join(PATIENCE_MS)
        assertTrue("a phone was not answered", answered)
    }

    @Test
    fun `a phone is answered while four TVs hang, and taking one back ends its poll and its stalled streams`() {
        val ids = (6..9).map { "tv-0a1b2c3d-1111-4222-8333-44445555666$it" }
        ids.forEach(::hangs)
        waitUntil("all four are inside") { door.tvsInside().size == ids.size }

        repeat(3) { aPhoneIsAnswered() }

        watch.look()
        takenBack += ids.first()
        watch.look()

        waitUntil("the one that was taken back has gone") { door.tvsInside() == ids.drop(1).toSet() }
        aPhoneIsAnswered()
    }

    private companion object {
        const val SESSION = "0123456789abcdef"
        const val LONG_MS = 60_000L
        const val PATIENCE_MS = 10_000L
        const val ASKS_AGAIN = 6
    }
}
