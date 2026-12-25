package com.dewijones92.totum.cli.serve.relay

import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.cast.StreamRelay
import com.dewijones92.totum.cli.serve.cast.doneWith
import com.dewijones92.totum.cli.serve.relay.BreakingHost.Answer
import com.dewijones92.totum.cli.serve.relay.BreakingHost.Asked
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.Collections

class SpeakerRelayTest {

    private val bytes = ByteArray(1_000_000) { (it % 251).toByte() }
    private val half = bytes.size / 2
    private val logged = Collections.synchronizedList(mutableListOf<String>())
    private val http = OkHttpClient.Builder().followRedirects(false).build()
    private val hosts = mutableListOf<BreakingHost>()

    init {
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
    }

    @After
    fun tidy() {
        Diag.sink = Diag.Sink { _, _, _, _ -> }
        hosts.forEach { it.close() }
    }

    private fun host(answer: (Asked) -> Answer) = BreakingHost(answer).also { hosts += it }

    private fun relay(youTube: Boolean = false, mayReach: (InetAddress) -> Boolean = { true }) = StreamRelay(
        carriesUrl = { youTube },
        ordinary = OrdinarySounds(SourceFetch(mayReach, readTimeoutMs = 1_000)),
        soundOf = { label, mayAskAgain -> RelayedSound(label, sleep = {}, mayAskAgain = mayAskAgain) },
    )

    private fun streams(relay: StreamRelay = relay(), mayAskYouTubeAgain: () -> Boolean = { true }) =
        PiStreams(ProcessedSound("ffmpeg-not-run") { null }, null, 0, relay, mayAskYouTubeAgain = mayAskYouTubeAgain)

    private fun get(address: String, vararg headers: Pair<String, String>): Response =
        http.newCall(Request.Builder().url(address).apply { headers.forEach { header(it.first, it.second) } }.build())
            .execute()

    private fun Response.all(): ByteArray = use { it.body.bytes() }

    private fun Response.untilItBreaks(): Int = use { response ->
        val source = response.body.byteStream()
        val buffer = ByteArray(8_192)
        generateSequence { runCatching { source.read(buffer) }.getOrDefault(-1).takeIf { it >= 0 } }.sum()
    }

    @Test
    fun `a podcast arrives whole, asked for once, with the player's own name and headers`() {
        val host = host { BreakingHost.file(bytes, it) }
        val s = streams()
        val address = s.forSpeaker("bar", host.url("talk.mp3"))
        assertTrue(address, Regex("""http://127\.0\.0\.1:\d+/y/[0-9a-f]{32}\.mp3""").matches(address))

        assertArrayEquals(bytes, get(address, "User-Agent" to "Lavf/61.7.100", "Accept" to "*/*").all())

        val asked = host.asked.single()
        assertEquals("Lavf/61.7.100", asked.headers["user-agent"])
        assertEquals("*/*", asked.headers["accept"])
        assertEquals("nothing that would shrink the sound", "identity", asked.headers["accept-encoding"])
        assertNull(asked.headers["range"])
        assertNull(s.cutShort(address))
    }

    @Test
    fun `redirects are followed, and each host sees the player's headers`() {
        val host = host {
            if (it.path == "/tracker") Answer(302, mapOf("Location" to "/real.mp3")) else BreakingHost.file(bytes, it)
        }

        val got = get(streams().forSpeaker("bar", host.url("tracker")), "User-Agent" to "Lavf/61.7.100").all()

        assertArrayEquals(bytes, got)
        assertEquals(listOf("/tracker", "/real.mp3"), host.asked.map { it.path })
        assertTrue(host.asked.all { it.headers["user-agent"] == "Lavf/61.7.100" })
    }

    @Test
    fun `a seek asks the source for that part and is answered with it`() {
        val host = host { BreakingHost.file(bytes, it) }

        val answer = get(streams().forSpeaker("bar", host.url("talk.mp3")), "Range" to "bytes=600000-")

        assertEquals(206, answer.code)
        assertEquals("bytes 600000-999999/1000000", answer.header("Content-Range"))
        assertEquals("bytes", answer.header("Accept-Ranges"))
        assertArrayEquals(bytes.copyOfRange(600_000, bytes.size), answer.all())
        assertEquals(listOf("bytes=600000-"), host.asked.map { it.headers["range"] })
    }

    @Test
    fun `a host that ignores a range is passed on as the 200 it answered, from the beginning`() {
        val host = host { BreakingHost.file(bytes, Asked(it.path, it.headers - "range", it.nth)) }

        val answer = get(streams().forSpeaker("bar", host.url("talk.mp3")), "Range" to "bytes=600000-")

        assertEquals(200, answer.code)
        assertNull(answer.header("Content-Range"))
        assertArrayEquals(bytes, answer.all())
    }

    @Test
    fun `a 200 is never glued on as the rest of a sound that broke off`() {
        val host = host {
            val rangeIgnored = Asked(it.path, it.headers - "range", it.nth)
            BreakingHost.file(bytes, rangeIgnored, breaksAt = if (it.nth == 1) half else bytes.size)
        }
        val s = streams()
        val address = s.forSpeaker("bar", host.url("talk.mp3"))

        assertEquals(half, get(address).untilItBreaks())

        assertEquals(2, host.asked.size)
        assertNotNull(s.cutShort(address))
    }

    private fun leftToThePlayer(answer: (Asked) -> Answer) {
        val host = host(answer)
        val s = streams()
        val address = s.forSpeaker("bar", host.url("talk"))

        val reply = get(address)

        assertEquals(302, reply.code)
        assertEquals(host.url("talk"), reply.header("Location"))
        assertNull(s.cutShort(address))
    }

    @Test
    fun `an answer without a length is left to the player, as before`() = leftToThePlayer {
        val chunks = "3\r\nabc\r\n0\r\n\r\n".toByteArray()
        Answer(200, mapOf("Content-Type" to "audio/mpeg", "Transfer-Encoding" to "chunked"), chunks)
    }

    @Test
    fun `a compressed answer is left to the player, because its length is not the sound's`() = leftToThePlayer {
        Answer(200, mapOf("Content-Encoding" to "gzip", "Content-Length" to "3"), "abc".toByteArray())
    }

    @Test
    fun `a playlist is left to the player`() = leftToThePlayer {
        Answer(200, mapOf("Content-Type" to "audio/x-mpegurl", "Content-Length" to "3"), "abc".toByteArray())
    }

    @Test
    fun `an empty file and a tiny one arrive as they are`() {
        listOf(ByteArray(0), byteArrayOf(1, 2, 3)).forEach { small ->
            val host = host { Answer(200, mapOf("Content-Length" to "${small.size}"), small) }
            val s = streams()
            val address = s.forSpeaker("bar", host.url("small.mp3"))

            assertArrayEquals(small, get(address).all())

            assertEquals(1, host.asked.size)
            assertNull(s.cutShort(address))
        }
    }

    private fun afterABreak(
        first: Map<String, String>,
        then: Map<String, String>,
        rest: ByteArray = bytes,
    ): Pair<Int, SoundCut?> {
        val host = host {
            if (it.nth == 1) {
                BreakingHost.file(bytes, it, breaksAt = half, marks = first)
            } else {
                BreakingHost.file(rest, it, marks = then)
            }
        }
        val s = streams()
        val address = s.forSpeaker("bar", host.url("talk.mp3"))
        val got = get(address).untilItBreaks()
        assertEquals("bytes=$half-999999", host.asked[1].headers["range"])
        return got to s.cutShort(address)
    }

    @Test
    fun `the rest is joined on when its tag or else its date is the same, or when it never had either`() {
        listOf(
            mapOf("ETag" to "\"a\""),
            mapOf("ETag" to "W/\"a\""),
            mapOf("Last-Modified" to "Fri, 25 Dec 2026 10:00:00 GMT"),
        ).forEach { assertEquals("$it", bytes.size to null, afterABreak(it, it)) }
        assertFalse(logged.toString(), logged.any { "joinedOn=total only" in it })

        assertEquals(bytes.size to null, afterABreak(emptyMap(), emptyMap()))
        assertTrue(logged.toString(), logged.any { "by the relay" in it && "joinedOn=total only" in it })
    }

    @Test
    fun `the rest is not joined on when it may be another file`() {
        val tag = mapOf("ETag" to "\"a\"")
        listOf(
            "another tag" to afterABreak(tag, mapOf("ETag" to "\"b\"")),
            "no tag any more" to afterABreak(tag, emptyMap()),
            "a tag only now" to afterABreak(emptyMap(), tag),
            "another length and no tag" to afterABreak(emptyMap(), emptyMap(), rest = bytes + 1),
            "another length" to afterABreak(tag, tag, rest = bytes + 1),
        ).forEach { (what, came) ->
            assertEquals(what, half, came.first)
            assertNotNull(what, came.second)
        }
    }

    @Test
    fun `a host that refuses the rest is asked once, and not again when the player asks`() {
        listOf(403, 429).forEach { refusal ->
            val host = host {
                if (it.nth == 1) BreakingHost.file(bytes, it, breaksAt = half) else Answer(refusal, emptyMap())
            }
            val s = streams()
            val address = s.forSpeaker("bar", host.url("talk.mp3"))
            assertEquals(half, get(address).untilItBreaks())

            assertEquals(refusal, get(address, "Range" to "bytes=$half-").use { it.code })

            assertEquals(2, host.asked.size)
            assertNotNull(s.cutShort(address))
        }
    }

    @Test
    fun `a player that asks by itself for the rest of another file is not given it, and the sound stays cut short`() {
        val tag = mapOf("ETag" to "\"a\"")
        val another = mapOf("ETag" to "\"b\"")
        val playlist = mapOf("Content-Type" to "audio/x-mpegurl", "Content-Length" to "3")
        val none = emptyMap<String, String>()
        val longer = bytes + ByteArray(1)
        listOf<Triple<String, Map<String, String>, (Asked) -> Answer>>(
            Triple("another tag", tag) { BreakingHost.file(bytes, it, marks = another) },
            Triple("no tag any more", tag) { BreakingHost.file(bytes, it, marks = none) },
            Triple("a tag only now", none) { BreakingHost.file(bytes, it, marks = tag) },
            Triple("another length", tag) { BreakingHost.file(longer, it, marks = tag) },
            Triple("another length and no tag", none) { BreakingHost.file(longer, it, marks = none) },
            Triple("the whole file again", tag) {
                BreakingHost.file(bytes, Asked(it.path, it.headers - "range", it.nth), marks = tag)
            },
            Triple("a playlist", tag) { Answer(200, playlist, ByteArray(3)) },
        ).forEach { (what, first, then) ->
            val host = host {
                if (it.nth == 1) BreakingHost.file(bytes, it, breaksAt = half, marks = first) else then(it)
            }
            val s = streams()
            val address = s.forSpeaker("bar", host.url("talk.mp3"))
            assertEquals(what, half, get(address).untilItBreaks())

            get(address, "Range" to "bytes=$half-").use {
                assertEquals(what, 502, it.code)
                assertEquals(what, 0, it.body.bytes().size)
            }

            assertNotNull(what, s.cutShort(address))
        }
    }

    @Test
    fun `a player that asks by itself for the rest of the same file is given it, and the sound is whole`() {
        listOf(
            mapOf("ETag" to "\"a\"") to "joinedOn=total and mark",
            emptyMap<String, String>() to "joinedOn=total only",
        ).forEach { (marks, said) ->
            val host = host {
                when (it.nth) {
                    1 -> BreakingHost.file(bytes, it, breaksAt = half, marks = marks)
                    in 2..4 -> Answer(503, emptyMap())
                    else -> BreakingHost.file(bytes, it, marks = marks)
                }
            }
            val s = streams()
            val address = s.forSpeaker("bar", host.url("talk.mp3"))
            assertEquals(half, get(address).untilItBreaks())
            assertNotNull(s.cutShort(address))

            val rest = get(address, "Range" to "bytes=$half-").all()

            assertArrayEquals(bytes.copyOfRange(half, bytes.size), rest)
            assertNull(s.cutShort(address))
            assertTrue(logged.toString(), logged.any { "by the player" in it && said in it })
        }
    }

    @Test
    fun `a seek to another place in a file that changed is answered as before`() {
        val host = host {
            BreakingHost.file(
                bytes,
                it,
                breaksAt = if (it.nth == 1) half else bytes.size,
                marks = mapOf("ETag" to "\"${it.nth}\""),
            )
        }
        val s = streams()
        val address = s.forSpeaker("bar", host.url("talk.mp3"))
        assertEquals(half, get(address).untilItBreaks())

        assertEquals(206, get(address, "Range" to "bytes=600000-").use { it.code })
    }

    @Test
    fun `a player that is done gives its place in the relay back, and hears whether it was cut short`() {
        val host = host { BreakingHost.file(bytes, it, breaksAt = half) }
        val s = streams()
        val broken = s.forSpeaker("bar", host.url("talk.mp3"))
        val whole = s.forSpeaker("mic", host.url("other.mp3"))
        get(broken).untilItBreaks()

        assertNotNull(s.doneWith(broken))
        assertNull(s.doneWith(whole))

        assertEquals(0, s.relayed())
        assertEquals(404, get(broken).use { it.code })
    }

    @Test
    fun `asking for what lies after the end is answered with the source's own 416, and the sound still plays`() {
        val host = host { BreakingHost.file(bytes, it) }
        val s = streams()
        val address = s.forSpeaker("bar", host.url("talk.mp3"))

        repeat(2) {
            get(address, "Range" to "bytes=${bytes.size}-").use { past ->
                assertEquals(416, past.code)
                assertEquals("bytes */1000000", past.header("Content-Range"))
            }
        }

        assertArrayEquals(bytes, get(address).all())
        assertEquals(3, host.asked.size)
        assertNull(s.cutShort(address))
    }

    @Test
    fun `a 416 for the rest joins nothing on, and the sound may be asked for again`() {
        listOf(false to 1, true to 2).forEach { (youTube, first) ->
            val host = host {
                when (it.nth) {
                    first -> BreakingHost.file(bytes, it, breaksAt = half)
                    first + 1 -> Answer(416, mapOf("Content-Range" to "bytes */$half"))
                    else -> BreakingHost.file(bytes, it)
                }
            }
            val s = streams(relay(youTube = youTube))
            val address = s.forSpeaker("bar", host.url("talk.mp3"))

            assertEquals(half, get(address).untilItBreaks())
            assertEquals(first + 1, host.asked.size)
            assertNotNull(s.cutShort(address))

            assertArrayEquals(bytes, get(address).all())
            assertNull(s.cutShort(address))
        }
    }

    @Test
    fun `a sound that is refused at the start says so to the player, and is asked for once`() {
        val host = host { Answer(429, emptyMap()) }
        val address = streams().forSpeaker("bar", host.url("talk.mp3"))

        repeat(3) { assertEquals(429, get(address).use { it.code }) }

        assertEquals(1, host.asked.size)
    }

    @Test
    fun `a player that leaves in the middle has not been cut short`() {
        val host = host { BreakingHost.file(bytes, it) }
        val s = streams()
        val address = s.forSpeaker("bar", host.url("talk.mp3"))

        get(address).use { it.body.byteStream().readNBytes(10_000) }
        Thread.sleep(SETTLE_MS)

        assertNull(s.cutShort(address))
        assertEquals(1, host.asked.size)
    }

    @Test
    fun `a player that takes nothing for a while, paused or full, does not make the source look stalled`() {
        val long = ByteArray(24_000_000) { (it % 251).toByte() }
        val host = host { BreakingHost.file(long, it) }
        val s = streams()
        val address = s.forSpeaker("bar", host.url("talk.mp3"))

        val got = get(address).use { answer ->
            val source = answer.body.byteStream()
            val start = source.readNBytes(10_000)
            Thread.sleep(LONGER_THAN_THE_READ_LIMIT_MS)
            start + source.readAllBytes()
        }

        assertArrayEquals(long, got)
        assertEquals(1, host.asked.size)
        assertNull(s.cutShort(address))
    }

    @Test
    fun `a sound that comes from a machine at home is left to the player and not asked for`() {
        val host = host { BreakingHost.file(bytes, it) }

        val reply = get(streams(relay(mayReach = { false })).forSpeaker("bar", host.url("talk.mp3")))

        assertEquals(302, reply.code)
        assertTrue(host.asked.isEmpty())
    }

    @Test
    fun `an outside address that redirects into the home is refused, not followed`() {
        val host = host { Answer(302, mapOf("Location" to "/inside.mp3")) }
        var reached = 0

        val reply = get(streams(relay(mayReach = { reached++ == 0 })).forSpeaker("bar", host.url("talk.mp3")))

        assertEquals(403, reply.code)
        assertEquals(listOf("/talk.mp3"), host.asked.map { it.path })
    }

    @Test
    fun `playlists, addresses with a login, other YouTube streams and files are played as before`() {
        val sounds = OrdinarySounds()
        listOf(
            "https://example.com/live.m3u8?x=1",
            "https://example.com/radio.pls",
            "https://user:pass@example.com/private.mp3",
            "https://rr1---sn-aaa.googlevideo.com/videoplayback?sq=12",
            "/sounds/bell.mp3",
            "file:///sounds/bell.mp3",
            "",
        ).forEach { assertFalse(it, sounds.carries(it)) }
        assertTrue(sounds.carries("https://example.com/talk.mp3?token=abc"))
    }

    @Test
    fun `only a player on this machine is answered`() {
        val host = host { BreakingHost.file(bytes, it) }
        val relay = relay()
        val path = relay.offerSound("bar", host.url("talk.mp3")) { true }

        val reply = relay.handle(HttpRequest("GET", path, emptyMap(), "192.168.1.9"))

        assertEquals(404, (reply as HttpReply.Bytes).status)
        assertTrue(host.asked.isEmpty())
    }

    @Test
    fun `what is logged of a break names what was promised, passed and owed, and no address`() {
        val host = host { BreakingHost.file(bytes, it, breaksAt = half) }
        val s = streams()
        val address = s.forSpeaker("bar", host.url("talk.mp3?token=secret"))
        get(address).untilItBreaks()

        assertNotNull(s.cutShort(address))

        val said = logged.toList().joinToString("\n")
        assertTrue(said, said.contains("cut off [promised=1000000 passedTo=500000 owed=500000"))
        val token = address.substringAfter("/y/").substringBefore('.')
        listOf("secret", host.url(""), token).forEach { assertFalse("$it in $said", said.contains(it)) }
    }

    @Test
    fun `a YouTube sound that breaks off is asked for from the same byte, still in ranges`() {
        val host = host { BreakingHost.file(bytes, it, breaksAt = if (it.nth == 2) half else bytes.size) }
        val s = streams(relay(youTube = true))
        val address = s.forSpeaker("bar", host.url("videoplayback"))

        assertArrayEquals(bytes, get(address).all())

        val ranges = host.asked.map { it.headers["range"] }
        assertEquals(listOf("bytes=0-0", "bytes=0-999999", "bytes=$half-999999"), ranges)
        assertNull(s.cutShort(address))
    }

    @Test
    fun `YouTube refusing the rest is not asked again, nor asked at all while it is left alone`() {
        listOf(true to 3, false to 2).forEach { (mayAsk, requests) ->
            val host = host {
                if (it.nth <= 2) BreakingHost.file(bytes, it, breaksAt = half) else Answer(403, emptyMap())
            }
            val s = streams(relay(youTube = true), mayAskYouTubeAgain = { mayAsk })
            val address = s.forSpeaker("bar", host.url("videoplayback"))

            assertEquals(half, get(address).untilItBreaks())

            assertEquals(requests, host.asked.size)
            assertEquals(true, s.cutShort(address)?.heard)
        }
    }

    @Test
    fun `a YouTube sound that never began ends as cut short, and says that nothing was heard`() {
        val host = host { BreakingHost.file(bytes, it, breaksAt = 0) }
        val s = streams(relay(youTube = true))
        val address = s.forSpeaker("bar", host.url("videoplayback?clen=${bytes.size}"))

        assertEquals(0, runCatching { get(address).untilItBreaks() }.getOrDefault(0))

        assertEquals("asked and asked again", 1 + RelayedSound.TRIES_IN_A_ROW, host.asked.size)
        assertEquals(false, s.cutShort(address)?.heard)
    }

    @Test
    fun `while YouTube is left alone the relay does not ask by itself, but passes on what the player asks`() {
        val host = host { BreakingHost.file(bytes, it, breaksAt = if (it.nth <= 2) half else bytes.size) }
        val s = streams(relay(youTube = true), mayAskYouTubeAgain = { false })
        val address = s.forSpeaker("bar", host.url("videoplayback"))
        assertEquals(half, get(address).untilItBreaks())
        assertEquals(2, host.asked.size)
        assertNotNull(s.cutShort(address))

        val rest = get(address, "Range" to "bytes=$half-").all()

        assertArrayEquals(bytes.copyOfRange(half, bytes.size), rest)
        assertNull(s.cutShort(address))
    }

    @Test
    fun `a YouTube sound for a TV is relayed as before, and its breaks are neither healed nor counted`() {
        val host = host { BreakingHost.file(bytes, it, breaksAt = if (it.nth == 1) bytes.size else half) }
        val s = streams(relay(youTube = true))
        val address = s.locally("LG TV", host.url("videoplayback"))

        assertEquals(half, get(address).untilItBreaks())

        assertEquals(2, host.asked.size)
        assertNull(s.cutShort(address))
    }

    private companion object {
        const val SETTLE_MS = 300L
        const val LONGER_THAN_THE_READ_LIMIT_MS = 2_500L
    }
}
