package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.CastRung
import com.dewijones92.totum.playback.cast.CastStreamServer
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.control.JdkUpnpHttp
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.SsdpDiscovery
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class RealKodiTest {

    @get:Rule val name = TestName()

    private class Seen(val time: Int, val length: Int, val codec: String, val sound: String, val title: String) {
        override fun toString() = "$time s of $length s, picture=$codec sound=$sound \"$title\""
    }

    private val out = File(System.getenv("TOTUM_KODI_OUT") ?: "out")
    private val media = File(System.getenv("TOTUM_KODI_MEDIA") ?: "media")
    private val ended = CopyOnWriteArrayList<Boolean>()
    private val tvs = PiCastTvs()
    private val began = System.currentTimeMillis()
    private lateinit var control: DlnaControl
    private lateinit var server: CastStreamServer
    private var web: HttpServer? = null

    @Before
    fun connect() {
        assumeTrue("no real Kodi here", System.getenv("TOTUM_REAL_KODI") == "1")
        out.mkdirs()
        say("== ${name.methodName}")
        Diag.sink = Diag.Sink { _, tag, message, error -> say("      $tag $message ${error ?: ""}") }
        server = CastStreamServer(
            engines = { request ->
                FfmpegAudioEngine(request.label, request.source, SoundSettings(), null, ProcessedSound())
            },
            skipSilence = { false },
            host = PiCastHost("http://${System.getenv("TOTUM_KODI_IP")}:$PORT"),
            tvs = tvs,
            tools = piMediaTools(File(out, "work").also { it.mkdirs() }),
            port = PORT,
        )
        control = DlnaControl(System.getenv("TOTUM_KODI_DESCRIPTION") ?: checkNotNull(found.descriptionUrl), "Kodi")
        control.onEnded = { failed -> ended += failed }
        assertTrue(runBlocking { control.reachable() })
    }

    @After
    fun tidy() {
        if (!::control.isInitialized) return
        control.stop()
        within(5, "Kodi stops") { players() == "[]" }
        server.stopAll()
        web?.stop(0)
        Diag.sink = Diag.Sink { _, _, _, _ -> }
    }

    private fun say(line: String) = synchronized(ended) {
        File(out, "report.txt")
            .appendText("%6.1f %s\n".format((System.currentTimeMillis() - began) / MILLIS, line))
    }

    private fun rpc(method: String, params: String = "{}"): JsonObject = Json.parseToJsonElement(
        JdkUpnpHttp().post(
            "http://127.0.0.1:${System.getenv("TOTUM_KODI_RPC_PORT") ?: "8080"}/jsonrpc",
            mapOf("Content-Type" to "application/json"),
            """{"jsonrpc":"2.0","id":1,"method":"$method","params":$params}""",
        ).body,
    ).jsonObject

    private fun players(): String = rpc("Player.GetActivePlayers")["result"].toString()

    private fun kodi(): Seen {
        val labels = listOf(
            "Player.Time(hh:mm:ss)",
            "Player.Duration(hh:mm:ss)",
            "VideoPlayer.VideoCodec",
            "VideoPlayer.AudioCodec",
            "Player.Title",
        )
        val asked = labels.joinToString(",", "{\"labels\":[", "]}") { "\"$it\"" }
        val said = rpc("XBMC.GetInfoLabels", asked).getValue("result").jsonObject
        val told = labels.map { said[it]?.jsonPrimitive?.contentOrNull.orEmpty() }
        return Seen(seconds(told[0]), seconds(told[1]), codec = told[2], sound = told[3], title = told[4])
    }

    private fun seconds(text: String): Int =
        text.split(':').mapNotNull { it.toIntOrNull() }.fold(0) { sum, part -> sum * SIXTY + part }

    private fun within(limitSeconds: Int, what: String, met: () -> Boolean) {
        val from = System.currentTimeMillis()
        while (!met()) {
            val waited = (System.currentTimeMillis() - from) / MILLIS
            assertTrue("not within ${waited}s: $what; Kodi: ${kodi()}, players ${players()}", waited < limitSeconds)
            Thread.sleep(LOOK_MS)
        }
        say("  $what after ${System.currentTimeMillis() - from} ms; Kodi: ${kodi()}")
    }

    private fun picture(shot: String) {
        ProcessBuilder(
            listOf("ffmpeg", "-y", "-loglevel", "error", "-f", "x11grab", "-video_size", "1280x720", "-i") +
                listOf(System.getenv("DISPLAY") ?: ":99", "-frames:v", "1", File(out, "$shot.png").path),
        ).inheritIO().start().waitFor()
    }

    private fun file(name: String) = CastItem(name, File(media, name).absolutePath)

    private fun play(item: CastItem, from: Int = 0) {
        tvs.expect(item.mediaId, PiCastTv("Kodi", { CastScreen.of(control.model) }) { control.model })
        val url = checkNotNull(server.urlFor(item, control.format))
        val mime = CastFormat.mimeOf(url, control.format)
        control.load(url, mime, item.mediaId, from * MILLIS.toLong(), server.sendsPicture(url))
    }

    private fun showsPicture(codec: String, place: IntRange) =
        within(START_SECONDS, "shows $codec at $place s") { kodi().let { it.codec == codec && it.time in place } }

    private fun keepsMoving() {
        val from = kodi().time
        within(START_SECONDS, "moves on from $from s") { kodi().time in from + 2..from + 9 }
    }

    private fun asYouTubeGivesIt(): CastItem {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { web = it }
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange ->
            val bytes = File(media, exchange.requestURI.path.substringAfterLast('/')).readBytes()
            val asked = exchange.requestHeaders.getFirst("Range")?.removePrefix("bytes=").orEmpty().split('-')
            val first = asked.first().toIntOrNull() ?: 0
            val last = (asked.getOrNull(1)?.toIntOrNull() ?: bytes.lastIndex).coerceAtMost(bytes.lastIndex)
            exchange.responseHeaders.add("Content-Range", "bytes $first-$last/${bytes.size}")
            exchange.responseHeaders.add("Content-Type", "video/mp4")
            exchange.sendResponseHeaders(PARTIAL, (last - first + 1).toLong())
            runCatching { exchange.responseBody.use { it.write(bytes, first, last - first + 1) } }
        }
        server.start()
        val where = "http://127.0.0.1:${server.address.port}/googlevideo.com"
        return CastItem(
            "youtube",
            "$where/apart-picture.mp4",
            separateAudioUrl = "$where/apart-sound.m4a",
            ladder = listOf(CastRung("$where/apart-picture.mp4", 720, "avc1.64001f")),
            durationMs = 40_000,
        )
    }

    @Test
    fun `a video shows its picture, pauses, is sought while paused, and ends once`() {
        play(file("video.mp4"))
        showsPicture("h264", 1..6)
        keepsMoving()
        picture("video")

        control.pause(true)
        within(5, "we read paused") { control.reading()?.paused == true }
        control.seek(28_000)
        Thread.sleep(2_500)
        assertEquals(28_000L, control.reading()?.positionMs)
        control.pause(false)
        showsPicture("h264", 27..33)

        control.seek(35_000)
        within(20, "it is over") { ended.isNotEmpty() }
        Thread.sleep(2_500)
        assertEquals(listOf(false), ended.toList())
    }

    @Test
    fun `a video whose picture and sound come apart starts at its place and can be sought`() {
        play(asYouTubeGivesIt(), from = 10)
        showsPicture("h264", 10..16)
        assertEquals(40, kodi().length)
        keepsMoving()
        control.seek(25_000)
        showsPicture("h264", 25..31)
        keepsMoving()
        picture("apart")
    }

    @Test
    fun `an HEVC video as a phone's camera writes it shows its picture from its place`() {
        play(file("camera-hevc.mp4"), from = 6)
        showsPicture("hevc", 6..12)
        keepsMoving()
        picture("camera-hevc")
    }

    @Test
    fun `a song stays a song and starts at its place`() {
        play(file("song.m4a"), from = 12)
        within(START_SECONDS, "plays the song from its place") { kodi().let { it.time in 12..18 && it.codec == "" } }
        assertTrue(players(), players().contains("\"audio\""))
        keepsMoving()
        picture("song")
    }

    @Test
    fun `the queue goes on from a video to a song, and a tap on another video takes over`() {
        val next = mutableListOf(file("song.m4a"))
        control.onEnded = { failed ->
            ended += failed
            next.removeFirstOrNull()?.let(::play)
        }
        play(file("short.mp4"))
        within(25, "the song follows") { kodi().title == "song.m4a" && kodi().time in 1..9 }
        assertEquals(listOf(false), ended.toList())

        play(file("vp9.webm"))
        showsPicture("vp9", 1..6)
        play(file("av1.mp4"), from = 8)
        showsPicture("av1", 8..14)
        keepsMoving()
        picture("av1")
        assertEquals(listOf(false), ended.toList())
    }

    private companion object {
        const val PORT = 8099
        const val PARTIAL = 206
        const val SIXTY = 60
        const val MILLIS = 1000.0
        const val LOOK_MS = 200L
        const val START_SECONDS = 20

        val found: DiscoveredDevice by lazy {
            checkNotNull((1..3).firstNotNullOfOrNull { SsdpDiscovery.scan().firstOrNull() }) { "Kodi was not found" }
        }
    }
}
