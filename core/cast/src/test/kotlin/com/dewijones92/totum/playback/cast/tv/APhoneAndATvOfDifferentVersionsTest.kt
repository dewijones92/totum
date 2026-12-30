package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import com.dewijones92.totum.playback.cast.NowPlaying
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.ScreenTransportCommand
import com.dewijones92.totum.playback.cast.airplay.SrpClient
import com.dewijones92.totum.playback.cast.airplay.SrpServer
import com.dewijones92.totum.playback.cast.control.CanPlay
import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.control.DecodedBy
import com.dewijones92.totum.playback.cast.control.Hdr
import com.dewijones92.totum.playback.cast.control.JdkUpnpHttp
import com.dewijones92.totum.playback.cast.control.Says
import com.dewijones92.totum.playback.cast.control.runSuspend
import com.dewijones92.totum.playback.cast.queryOf
import com.dewijones92.totum.playback.cast.screenProfile
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class APhoneAndATvOfDifferentVersionsTest {
    private class Written(version: Int) {
        private val lines = checkNotNull(javaClass.getResource("/totum-tv/version-$version.txt")) {
            "the messages of version $version are not written down in totum-tv/version-$version.txt"
        }.readText().lines().filter { ' ' in it }.associate { it.substringBefore(' ') to it.substringAfter(' ') }

        operator fun get(name: String): String = lines.getValue(name)

        fun bytes(name: String): ByteArray = TvWire.bytes(this[name])!!
    }

    private val all = (TvWire.OLDEST_UNDERSTOOD..TvWire.VERSION).map(::Written)
    private val servers = CopyOnWriteArrayList<CastHttpServer>()
    private val receivers = CopyOnWriteArrayList<TvReceiver>()
    private val http = JdkUpnpHttp()

    @After
    fun stop() {
        receivers.forEach(TvReceiver::stop)
        servers.forEach(CastHttpServer::stop)
    }

    private fun serve(reply: (HttpRequest) -> HttpReply): Int =
        CastHttpServer(reply, InetAddress.getByName("127.0.0.1")).also(servers::add).start(0)

    private fun json(body: String, status: Int = Http.OK) =
        HttpReply.Bytes(status, "application/json", body.toByteArray())

    private fun ask(port: Int, path: String): String = http.get("http://127.0.0.1:$port$path").body

    private fun String.with(name: String, value: String) =
        replace(Regex("([?&]$name=)[^&]*")) { it.groupValues[1] + value }

    private fun kindOf(value: JsonElement): String = when {
        value is JsonNull -> "nothing"
        value is JsonPrimitive && value.isString -> "text"
        value is JsonPrimitive && value.content in setOf("true", "false") -> "yes or no"
        value is JsonPrimitive -> "a number"
        else -> "more"
    }

    private fun assertStillSays(old: JsonObject, now: JsonObject): Unit = old.forEach { (name, value) ->
        val said = now[name]
        assertNotNull("\"$name\" is gone from $now", said)
        val kinds = setOf(kindOf(value), kindOf(said!!)) - "nothing"
        assertTrue("\"$name\" was ${kindOf(value)} in $old and is ${kindOf(said)} in $now", kinds.size <= 1)
        if (value is JsonObject && said is JsonObject) assertStillSays(value, said)
    }

    private fun assertStillSays(old: String, now: String) =
        assertStillSays(TvWire.json.parseToJsonElement(old).jsonObject, TvWire.json.parseToJsonElement(now).jsonObject)

    private fun assertStillAsks(old: String, now: String) {
        assertEquals(old.substringBefore('?'), now.substringBefore('?'))
        assertEquals("in $now", emptySet<String>(), queryOf(old).keys - queryOf(now).keys)
    }

    @Test
    fun `the PIN, the keys and the signature come out as they always did`() = all.forEach { old ->
        val tv = SrpServer(old["pin"], salt = old.bytes("salt"), privateKeyBytes = old.bytes("tv-private-key"))
        assertArrayEquals(old.bytes("tv-key"), tv.publicKeyBytes())
        val accepted = tv.judge(old.bytes("phone-key"), old.bytes("phone-proof"))!!
        assertArrayEquals(old.bytes("tv-proof"), accepted.proof)
        assertArrayEquals(old.bytes("session-key"), accepted.sessionKey)

        val phone = SrpClient(pin = old["pin"], privateKeyBytes = old.bytes("phone-private-key"))
        val said = phone.processChallenge(old.bytes("salt"), old.bytes("tv-key"))
        assertArrayEquals(old.bytes("phone-key"), said.clientPublicKey)
        assertArrayEquals(old.bytes("phone-proof"), said.clientProof)
        assertArrayEquals(old.bytes("tv-proof"), said.expectedServerProof)

        val secret = TvKeys.secret(old.bytes("session-key"), OLD_PHONE, TV_ID)
        assertEquals(old["secret"], secret)
        assertEquals(old["screen-key"], TvKeys.screenKey(secret, old["once"]))
        assertEquals(old["once-proof"], TvKeys.prove(secret, old["once"], old["dare"]))
        val come = old["ask-come"].substringBefore(TvWire.SIGNATURE)
        assertEquals(old["signature"], TvKeys.sign(secret, "GET $come"))
    }

    @Test
    fun `this TV answers an older phone that pairs`() = all.forEach { old ->
        val port = tv(FakeTvPlayer(), FakeMemory().apply { keep(PairedPhone(OLD_PHONE, "A phone", old["secret"])) })

        assertStillSays(old["about"], ask(port, old["ask-about"]))
        assertStillSays(old["pair-start"], ask(port, old["ask-pair-start"]))
        assertStillSays(old["refusal"], ask(port, old["ask-pair-finish"]))
        assertStillSays(old["given-once"], ask(port, old["ask-once"]))
    }

    @Test
    fun `this phone pairs with an older TV in words that TV knows`() = all.forEach { old ->
        val asked = CopyOnWriteArrayList<String>()
        val port = serve {
            asked += it.path
            when (it.path.substringBefore('?')) {
                old["ask-about"] -> json(old["about"])
                old["ask-pair-start"].substringBefore('?') -> json(old["pair-start"])
                else -> json(old["refusal"], Http.FORBIDDEN)
            }
        }
        val calls = TvCalls("127.0.0.1", port)

        val offer = (calls.startPairing(OLD_PHONE, "A phone") as TvAnswer.Yes).value
        assertEquals(TvAnswer.No(TvRefusal.WRONG_PIN, 30, 0), calls.finishPairing(offer, OLD_PHONE, "000000"))

        assertStillAsks(old["ask-pair-start"], asked[asked.size - 2])
        assertStillAsks(old["ask-pair-finish"], asked.last())
    }

    private fun tv(player: TvPlayer, memory: TvMemory): Int = TvReceiver(
        memory = memory,
        facts = { TvFacts(TV_ID, "A test TV", "AVC:1080", 1080) },
        player = player,
        timings = TvTimings(reportMs = 50, retryMs = 50, lostAfterMs = 60_000),
        onFace = {},
    ).also(receivers::add).start(0)

    @Test
    fun `an older phone plays on this TV`() = all.forEach { old ->
        val player = FakeTvPlayer().apply { plays = CanPlay.read(old["plays"]) }
        val memory = FakeMemory().apply { keep(PairedPhone(OLD_PHONE, "A phone", old["secret"])) }
        val port = tv(player, memory)
        val asked = CopyOnWriteArrayList<String>()
        val toSend = CopyOnWriteArrayList<String>()
        fun heard(call: String) = asked.lastOrNull { "/screen/$call" in it }
        val phone = serve {
            asked += it.path
            when (val call = it.path.substringBefore('?').substringAfterLast('/')) {
                "poll" -> {
                    val after = queryOf(it.path).getValue("after").toInt()
                    val due = toSend.withIndex().filter { (at, _) -> at + 1 > after }
                    if (due.isEmpty()) Thread.sleep(POLL_MS)
                    json(due.joinToString(",", "[", "]") { (at, command) -> """{"n":${at + 1},"command":$command}""" })
                }
                else -> json(old[call])
            }
        }
        val once = TvWire.json.parseToJsonElement(ask(port, old["ask-once"])).jsonObject.getValue("once")
        val come = old["ask-come"].substringBefore(TvWire.SIGNATURE)
            .with("port", phone.toString()).with("once", (once as JsonPrimitive).content)
        assertStillSays(old["come"], ask(port, "$come&sig=${TvKeys.sign(old["secret"], "GET $come")}"))

        toSend += listOf("load", "pause", "seek", "play", "rate", "volume").map(old::get)
        eventually("the last one arrives") { "volume 40" in player.told }
        assertEquals(listOf("load 1", "pause", "seek 61000", "play", "rate 1.5", "volume 40"), player.told - "stop")
        val load = player.lastLoad!!
        assertEquals(TvLoad(1, "http://127.0.0.1:$phone/c/a-token/manifest.mpd", 5_000, true, 1f, "A song"), load)

        eventually("the phone hears it play") { heard("state")?.let { queryOf(it)["playing"] } == "1" }
        receivers.last().press(TvKey.NEXT)
        eventually("the remote is heard") { heard("do")?.let { queryOf(it)["action"] } == "next" }
        listOf("ask-hello" to "hello", "ask-poll" to "poll", "ask-state-playing" to "state", "ask-do" to "do")
            .forEach { (then, call) -> assertStillAsks(old[then], heard(call)!!) }
        assertEquals("said beside what was always said", old["plays"], queryOf(heard("hello")!!)["plays"])

        toSend += old["load-anyway"]
        eventually("it is sent once more, to be played as far as it can be") { player.lastLoad?.load == 2L }
        assertTrue(player.lastLoad!!.playWhatYouCan)
        player.becomes(player.state.copy(cannot = CannotPlay.read(old["cannot"])))
        eventually("what does not play is told") { queryOf(heard("state")!!)["cannot"] == old["cannot"] }

        toSend += old["stop"]
        eventually("it stops") { player.told.last() == "stop" && queryOf(heard("state")!!)["playing"] == "0" }
        receivers.last().leave()
        eventually("it says goodbye") { heard("bye") != null }
        assertStillAsks(old["ask-bye"], heard("bye")!!)
    }

    @Test
    fun `this phone plays on an older TV`() = all.forEach { old ->
        val guests = TvGuests()
        val link = ScreenLink("the-page-key", { ByteArray(0) }, pollWaitMs = POLL_MS, guest = guests::screenFor)
        val buttons = CopyOnWriteArrayList<ScreenTransportCommand>()
        link.onCommand = { _, command -> buttons += command }
        val phonePort = serve { link.replyTo(it) ?: json("{}", Http.NOT_FOUND) }
        val phone = PhoneForTvs(link, guests) { ScreenPort.At(phonePort) }
        link.onReport = phone.listeners::report
        val paired = PairedTvsInMemory(OLD_PHONE, "A phone").apply { keep(TV_ID, old["secret"], StayChoice.VISIT) }
        var key = ""
        fun tvAsks(line: String): String = ask(phonePort, old[line].with("key", key))

        val port = serve {
            when (it.path.substringBefore('?')) {
                old["ask-about"] -> json(old["about"])
                old["ask-once"].substringBefore('?') -> {
                    assertStillAsks(old["ask-once"], it.path)
                    val dare = queryOf(it.path).getValue("dare")
                    val proof = TvKeys.prove(old["secret"], old["once"], dare)
                    json(old["given-once"].replace(old["once-proof"], proof))
                }
                else -> {
                    val signature = it.path.substringAfterLast("&sig=")
                    assertStillAsks(old["ask-come"], it.path)
                    val come = it.path.substringBeforeLast("&sig=")
                    if (TvKeys.sign(old["secret"], "GET $come") == signature) {
                        key = old["screen-key"]
                        thread { tvAsks("ask-hello") }
                    }
                    json(old["come"])
                }
            }
        }
        val control = TotumTvControl(TV_ID, TvCalls("127.0.0.1", port), paired, phone)
        val ended = CopyOnWriteArrayList<Boolean>()
        control.onEnded = { ended += it }
        assertTrue(control.whyUnreachable, runSuspend { control.reachable() })
        assertStillSays(old["hello"], tvAsks("ask-hello"))
        assertNull("an older TV does not say what it plays", control.canPlay)

        control.load("http://203.0.113.9:1234/c/a-token/manifest.mpd", "application/dash+xml", "A song", 5_000, false)
        control.pause(true)
        control.seek(61_000)
        control.pause(false)
        control.rate(1.5f)
        control.volume(40)
        control.stop()
        val sent = TvWire.json.parseToJsonElement(tvAsks("ask-poll")).jsonArray.map {
            it.jsonObject.getValue("command").jsonObject
        }
        listOf("load", "pause", "seek", "play", "rate", "volume", "stop").forEach { name ->
            val now = sent.firstOrNull { (it["do"] as JsonPrimitive).content == name }
            assertNotNull("no \"$name\" in $sent", now)
            assertStillSays(TvWire.json.parseToJsonElement(old[name]).jsonObject, now!!)
        }

        link.nowPlaying = NowPlaying("A song", "A band", true, TV_ID, 61_000, 180_000)
        assertStillSays(old["state"], tvAsks("ask-state-playing"))
        assertEquals(61_000L, control.reading()!!.positionMs)
        assertEquals(true, control.reading()!!.playing)
        assertStillSays(old["do"], tvAsks("ask-do"))
        assertEquals(listOf<ScreenTransportCommand>(ScreenTransportCommand.Next), buttons)
        tvAsks("ask-state-failed")
        assertEquals(TotumTvControl.wordsFor(TvFailure(TvFailure.Kind.PICTURE, "HEVC 2160p")), control.whyFailed)
        assertEquals(emptyList<CannotPlay>(), control.cannotPlay)
        control.load("http://203.0.113.9:1234/c/a-token/manifest.mpd", "application/dash+xml", "A song", 0, false)
        ask(phonePort, old["ask-state-ended"].with("key", key).with("load", "2"))
        assertEquals("a failure, then an honest end", listOf(true, false), ended)
        assertStillSays(old["bye"], tvAsks("ask-bye"))
        control.release()
    }

    @Test
    fun `two that are too far apart say which one to update, and nothing else is asked`() {
        val far = TvWire.VERSION + 5
        listOf(
            TvAbout(TV_ID, "A test TV", TvWire.OLDEST_UNDERSTOOD - 1, 0) to
                "Totum TV is too old there for this phone. Update it on the TV, and try again",
            TvAbout(TV_ID, "A test TV", far, far) to
                "it needs a newer Totum on this phone. Update Totum here, and try again",
        ).forEach { (about, words) ->
            val asked = CopyOnWriteArrayList<String>()
            val port = serve {
                asked += it.path
                json(TvWire.json.encodeToString(TvAbout.serializer(), about))
            }
            val calls = TvCalls("127.0.0.1", port)

            assertEquals(words, TotumTvControl.wordsFor(calls.startPairing(OLD_PHONE, "A phone") as TvAnswer.No))
            val come = calls.invite(OLD_PHONE, "a secret", 8765) { throw AssertionError("no key is made") }
            assertEquals(words, TotumTvControl.wordsFor(come as TvAnswer.No))
            assertEquals(setOf(TvWire.ABOUT), asked.toSet())
        }
    }

    @Test
    fun `a newer TV that still understands this phone is not refused`() {
        val port = serve {
            if (it.path == TvWire.ABOUT) {
                val spoken = """"version":${TvWire.VERSION + 5},"oldest":${TvWire.VERSION}"""
                json("""{"id":"$TV_ID","name":"A test TV",$spoken,"shows":["image/jpeg","image/heic"]}""")
            } else {
                json("""{"why":"A_REASON_OF_LATER","more":true}""", Http.FORBIDDEN)
            }
        }

        val said = TvCalls("127.0.0.1", port).startPairing(OLD_PHONE, "A phone")

        assertEquals(TvAnswer.No(TvRefusal.NOT_UNDERSTOOD), said)
    }

    @Test
    fun `what a TV says of itself is read and written as it is written down`() = all.forEach { old ->
        val plays = CanPlay.read(old["plays"])!!
        assertEquals(old["plays"], plays.onTheWire())
        assertEquals(Says.Yes(DecodedBy.HARDWARE), plays.picture("video/hevc", height = 2160, fps = 50, bits = 10))
        assertEquals(Says.No, plays.picture("video/av01", height = 1080))
        assertEquals(Says.Yes(DecodedBy.PASSED_ON), plays.sound("audio/eac3", channels = 6))
        assertEquals(setOf(Hdr.HDR10, Hdr.HLG), plays.hdr)

        val cannot = CannotPlay.read(old["cannot"])
        assertEquals(old["cannot"], CannotPlay.onTheWire(cannot))
        assertEquals(listOf(CannotPlay.Part.PICTURE, CannotPlay.Part.SOUND), cannot.map { it.part })
        assertEquals(listOf(CannotPlay.Why.TOO_SLOW, CannotPlay.Why.NO_DECODER), cannot.map { it.why })
    }

    @Test
    fun `whose TV it is is said in the words that are written down`() = all.forEach { old ->
        assertEquals(old["stay"], StayChoice.entries.joinToString(" ") { it.word })
    }

    @Test
    fun `a newer TV that says more of what it plays is read as before`() {
        val link = ScreenLink("the-page-key", { ByteArray(0) }, pollWaitMs = POLL_MS)
        val port = serve { link.replyTo(it) ?: json("{}", Http.NOT_FOUND) }
        val plays = """{"picture":[{"kind":"HEVC","by":"hardware","height":2160,"fps":60,"hdr":["HDR10"]}],""" +
            """"sound":[{"kind":"EAC3","by":"software"}]}"""
        val hello = all.last()["ask-hello"].with("key", "the-page-key")
            .with("codecs", "AVC%3A1080%2BKIND_OF_LATER%3A2160")
        val before = ask(port, hello)

        assertStillSays(before, ask(port, "$hello&plays=${URLEncoder.encode(plays, "UTF-8")}"))

        val screen = screenProfile(link.screen(TV_ID))
        assertEquals(setOf(VideoCodecFamily.AVC), screen.codecs)
        assertEquals(1080, screen.maxHeight)
    }

    private companion object {
        const val OLD_PHONE = "a-phone"
        const val POLL_MS = 100L
    }
}
