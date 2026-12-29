package com.dewijones92.totum.cli.serve.relay

import com.dewijones92.totum.cli.serve.KaraokeHidden
import com.dewijones92.totum.cli.serve.cast.CastFixtures
import com.dewijones92.totum.cli.serve.cast.ChromecastPlayer
import com.dewijones92.totum.cli.serve.cast.FakeCastControl
import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.cast.StreamRelay
import com.dewijones92.totum.cli.serve.cast.doneWith
import com.dewijones92.totum.cli.serve.cast.fetch
import com.dewijones92.totum.cli.serve.logLine
import com.dewijones92.totum.cli.serve.relay.BreakingHost.Answer
import com.dewijones92.totum.cli.serve.relay.BreakingHost.Asked
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.speakers.MpvPlayer
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.PatientUpstream
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * A program's arguments can be read by everybody on the Pi while it runs, and mpv writes a log of its own. The page is
 * made up, and only the relay finds its host.
 */
class NoPlayerSeesTheKaraokePageTest {

    private val dir = Files.createTempDirectory("karaoke-players").toFile()
    private val tools = Files.createTempDirectory("karaoke-tools").toFile()
    private val logged = CopyOnWriteArrayList<String>()
    private val before = Diag.sink
    private val hosts = mutableListOf<BreakingHost>()
    private val song = CastFixtures().tone("song.wav", SECONDS).readBytes()

    init {
        Diag.sink = Diag.Sink { _, tag, message, error -> logged += logLine(tag, message, error) }
    }

    @After
    fun tidy() {
        Diag.sink = before
        hosts.forEach { it.close() }
    }

    private fun songAt(answer: (Asked) -> Answer): String {
        val host = BreakingHost(answer).also { hosts += it }
        val address = host.url("sing/songs/r7/tin-boat.wav").replace("127.0.0.1", PAGE)
        return address.also(KaraokeHidden::file)
    }

    /** Writes down what it was started with, in [dir], and then does [body]. */
    private fun program(name: String, body: String): String = File(tools, name).apply {
        writeText("#!/bin/sh\nprintf '%s\\n' \"\$@\" >> '${File(dir, "$name.arguments").path}'\n$body\n")
        setExecutable(true)
    }.path

    /** Opens its address as mpv does, and says all that it sees on the way, so that its log has every address. */
    private val mpv = program(
        "mpv",
        """
        for last; do :; done
        case "${'$'}last" in
          http*) exec curl --silent --show-error --fail --location --verbose --output /dev/null "${'$'}last" ;;
          *) exec cat > /dev/null ;;
        esac
        """.trimIndent(),
    )

    private val processed = ProcessedSound(
        ffmpeg = program("ffmpeg", "exec ffmpeg \"\$@\""),
        ffprobe = program("ffprobe", "exec ffprobe \"\$@\""),
        weights = { null },
    )

    private val findsThePage = OkHttpClient.Builder().dns(
        object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = listOf(InetAddress.getLoopbackAddress())
        },
    ).build()

    private fun streams(base: String? = null, port: Int = 0, mayReach: (InetAddress) -> Boolean = { true }) =
        PiStreams(
            processed,
            base,
            port,
            StreamRelay(ordinary = OrdinarySounds(SourceFetch(mayReach, client = findsThePage))),
            upstream = { url, range -> PatientUpstream().get(url.replace(PAGE, "127.0.0.1"), range) },
        )

    /** Whether it failed. */
    private fun playOnASpeaker(
        address: String,
        sound: SoundSettings = SoundSettings(),
        streams: PiStreams = streams(),
    ): Boolean {
        val player = MpvPlayer("bar", dir, mpv, processed, streams::forSpeaker, doneWith = streams::doneWith)
        val ended = CompletableFuture<Boolean>()
        player.onEnded = { ended.complete(it) }
        player.play(PlayRequest(address, "none", sound, 0, picture = false, title = TITLE))
        return try {
            ended.get(LONGEST_S, TimeUnit.SECONDS)
        } finally {
            player.stop()
        }
    }

    private fun argumentsOf(name: String): String = File(dir, "$name.arguments").readText()

    private fun assertNothingTellsOfThePage() {
        val files = dir.walk().filter { it.isFile }.toList()
        assertTrue("nothing was written", files.isNotEmpty())
        val said = files.map { it.name to it.readText() } + logged.map { "the log" to it }
        said.forEach { (where, text) ->
            listOf(PAGE, "tin-boat", TITLE).forEach { assertFalse("$where has $it: $text", text.contains(it, true)) }
        }
    }

    @Test
    fun `a song on a speaker is played from the Pi's own relay, and mpv's arguments and log do not have the page`() {
        val failed = playOnASpeaker(songAt { BreakingHost.file(song, it) })

        assertFalse("$logged", failed)
        assertTrue(argumentsOf("mpv"), RELAYED.containsMatchIn(argumentsOf("mpv")))
        assertTrue("the stand-in wrote no log", "200" in File(dir, "mpv-bar.log").readText())
        assertNothingTellsOfThePage()
    }

    @Test
    fun `a song whose sound the Pi changes is opened by ffmpeg and ffprobe from the relay too`() {
        val failed = playOnASpeaker(songAt { BreakingHost.file(song, it) }, SoundSettings(boost = VolumeBoost.AUTO))

        assertFalse("$logged", failed)
        assertTrue(argumentsOf("ffmpeg"), RELAYED.containsMatchIn(argumentsOf("ffmpeg")))
        waitFor("ffprobe") {
            File(dir, "ffprobe.arguments").isFile && RELAYED.containsMatchIn(argumentsOf("ffprobe"))
        }
        assertNothingTellsOfThePage()
    }

    @Test
    fun `a song that the relay cannot pass on fails, and the player is not sent to the page for it`() {
        val sized = mapOf("Content-Length" to "3")
        val unfit = listOf(
            Answer(200, mapOf("Content-Type" to "audio/wav"), "abc".toByteArray()),
            Answer(200, sized + ("Content-Encoding" to "gzip"), "abc".toByteArray()),
            Answer(200, sized + ("Content-Type" to "text/html"), "abc".toByteArray()),
            Answer(404, emptyMap()),
        )
        unfit.forEach { answer -> assertFails("${answer.status} ${answer.headers}", songAt { answer }) }
        val atHome = streams(mayReach = { false })
        assertFails("at home", songAt { BreakingHost.file(song, it) }, atHome)
        assertFails("nobody there", "http://$PAGE:1/tin-boat.wav".also(KaraokeHidden::file))
    }

    private fun assertFails(what: String, address: String, streams: PiStreams = streams()) {
        assertTrue(what, playOnASpeaker(address, streams = streams))
        val said = File(dir, "mpv-bar.log").readText()
        assertFalse("$what: $said", "Location:" in said)
        assertNothingTellsOfThePage()
    }

    @Test
    fun `the sound of a song for a TV is made from the relay, and ffmpeg's arguments do not have the page`() {
        val port = TestPorts.free()
        val control = FakeCastControl()
        val streams = streams("http://pi:$port", port)
        val player = ChromecastPlayer("TV", control, streams)
        val address = songAt { BreakingHost.file(song, it) }
        val cast = CastItem("karaoke:tin-boat", address, listening = true, durationMs = SECONDS * 1_000L)

        player.play(PlayRequest(address, "10.0.0.5", SoundSettings(), 0, picture = false, title = "🎤", cast = cast))
        val folder = control.loads.last().url.replace("//pi:", "//127.0.0.1:").substringBeforeLast('/')
        val piece = fetch("$folder/audio/0.m4s")
        player.stop()

        assertEquals("$logged", 200, piece.status)
        assertEquals("moof", String(piece.body, 4, 4))
        assertTrue(argumentsOf("ffmpeg"), RELAYED.containsMatchIn(argumentsOf("ffmpeg")))
        assertNothingTellsOfThePage()
    }

    private fun waitFor(what: String, isThere: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(LONGEST_S)
        while (!isThere()) {
            assertTrue("$what never came: $logged", System.nanoTime() < until)
            Thread.sleep(20)
        }
    }

    private companion object {
        const val PAGE = "tunes.example"
        const val TITLE = "Tin boat"
        const val SECONDS = 9
        const val LONGEST_S = 60L
        val RELAYED = Regex("""http://127\.0\.0\.1:\d+/y/[0-9a-f]{32}\.wav""")
    }
}
