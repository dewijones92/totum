package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class FormatCorpusCastBrainTest {

    private val corpus = System.getenv("TOTUM_FORMAT_CORPUS")?.let(::File)
    private val port = TestPorts.free()
    private val remotePort = TestPorts.free()
    private val tv = FakeCastTv()
    private val scratch = Files.createTempDirectory("format-brain").toFile()
    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { false },
        host = FakeCastHost("http://pi:$port"),
        tvs = tv,
        tools = systemTools(),
        port = port,
    )
    private val remoteServer = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { false },
        host = FakeCastHost("http://pi:$remotePort"),
        tvs = tv,
        tools = null,
        port = remotePort,
    )

    private class Screen(val name: String, val screen: CastScreen, val format: CastFormat)

    private class Where(val name: String, val brain: CastStreamServer, val port: Int)

    private class Question(val id: String, val where: Where, val template: CastItem, val screen: Screen)

    private class Row(val id: String, val route: String, val screen: String, val outcome: String, val detail: String)

    private val screens = listOf(
        Screen("LG OLED65C24LA (Chromecast, DASH)", CastScreen.of("OLED65C24LA"), CastFormat.DASH),
        Screen("Chromecast Ultra (DASH)", CastScreen.of("Chromecast Ultra"), CastFormat.DASH),
        Screen("generic Chromecast (DASH)", CastScreen.of("Chromecast"), CastFormat.DASH),
        Screen(
            "Kodi on the Fire Stick (HLS)",
            CastScreen(
                "Kodi",
                setOf(VideoCodecFamily.AVC, VideoCodecFamily.HEVC, VideoCodecFamily.VP9),
                UHD,
                known = false,
                codecHeights = mapOf(VideoCodecFamily.AVC to FULL_HD),
            ),
            CastFormat.HLS,
        ),
        Screen(
            "PC screen in a browser that reports all four (DASH)",
            CastScreen(
                "a PC",
                setOf(VideoCodecFamily.AVC, VideoCodecFamily.HEVC, VideoCodecFamily.VP9, VideoCodecFamily.AV1),
                UHD,
                known = false,
            ),
            CastFormat.DASH,
        ),
        Screen("LG OLED65C24LA over AirPlay or DLNA (HLS)", CastScreen.of("OLED65C24LA"), CastFormat.HLS),
        Screen("AirPlay or DLNA TV that names no model (HLS)", CastScreen.of(null), CastFormat.HLS),
    )

    @After
    fun tidy() {
        server.stopAll()
        remoteServer.stopAll()
    }

    private fun systemTools(): MediaTools? {
        val ffmpeg = which("ffmpeg") ?: return null
        return MediaTools(
            ffmpeg,
            which("ffprobe"),
            File(scratch, "cache").apply { mkdirs() },
            File(scratch, "keep").apply { mkdirs() },
        )
    }

    private fun which(name: String): File? = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        .map { File(it, name) }.firstOrNull { it.canExecute() }

    private fun listedFiles(folder: File): List<File> {
        val manifest = folder.resolve("manifest.json").readText().substringBefore("\"photos\"")
        val listed = Regex("\"file\":\\s*\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toSet()
        return folder.listFiles().orEmpty().filter { it.isFile && it.name in listed }.sortedBy { it.name }
    }

    @Test
    fun whatTheBrainDoesWithEveryFileOfTheCorpus() {
        val folder = corpus?.takeIf { it.resolve("manifest.json").exists() }
        assumeTrue("TOTUM_FORMAT_CORPUS is not set to a corpus folder", folder != null)
        val files = listedFiles(checkNotNull(folder))
        val origin = RangeOrigin(files.associateBy { it.name })
        val here = Where("download on this machine", server, port)
        val there = Where("at an address", remoteServer, remotePort)
        val rows = ArrayList<Row>()
        try {
            for (file in files) {
                val id = file.nameWithoutExtension
                val local = CastItem("", file.path, durationMs = DURATION_MS)
                val remote = CastItem("", origin.url(file.name), durationMs = DURATION_MS)
                for (screen in screens) {
                    rows += ask(Question(id, here, local, screen))
                    rows += ask(Question(id, there, remote, screen))
                }
                println("dewidebug format-corpus brain: $id done")
            }
        } finally {
            origin.close()
        }
        File(folder, "cast-brain-matrix.json").writeText(json(rows))
    }

    private fun ask(question: Question): Row {
        val route = question.where.name
        val screen = question.screen.name
        val mediaId = "${question.id}|$screen|$route"
        fun row(outcome: String, detail: String) = Row(question.id, route, screen, outcome, detail)
        tv.screen = question.screen.screen
        return try {
            val url = question.where.brain.urlFor(question.template.copy(mediaId = mediaId), question.screen.format)
            if (url == null) {
                row("given as it is", "the brain declined to build a stream")
            } else {
                describe(url, question, mediaId, ::row)
            }
        } catch (e: UnreadableLayout) {
            row("error", "UnreadableLayout: ${e.message}")
        } catch (e: IOException) {
            row("error", "${e.javaClass.simpleName}: ${e.message}")
        } catch (e: IllegalStateException) {
            row("error", "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun describe(url: String, question: Question, mediaId: String, row: (String, String) -> Row): Row {
        val port = question.where.port
        val (status, body) = fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port"))
        val text = String(body)
        val hls = question.screen.format == CastFormat.HLS
        val picture = if (hls) text.contains("#EXT-X-STREAM-INF") else text.contains("contentType=\"video\"")
        val dash = Regex("""codecs="([^"]+)"""").findAll(text).map { it.groupValues[1] }
            .firstOrNull { !it.startsWith("mp4a") && it != "opus" }
        val codecs = dash ?: Regex("""CODECS="([^"]+)"""").find(text)?.groupValues?.get(1)
        val refused = tv.refused[mediaId]
        return when {
            status != HTTP_OK -> row("no manifest", "HTTP $status")
            picture -> row("picture", codecs.orEmpty())
            refused != null -> row("sound only (refused)", refused)
            else -> row("sound only", "no picture was found to send")
        }
    }

    private fun json(rows: List<Row>): String {
        fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\""
        return rows.joinToString(",\n", "[\n", "\n]\n") {
            "{\"id\":${quoted(it.id)},\"route\":${quoted(it.route)},\"screen\":${quoted(it.screen)}," +
                "\"outcome\":${quoted(it.outcome)},\"detail\":${quoted(it.detail)}}"
        }
    }

    private companion object {
        const val UHD = 2160
        const val FULL_HD = 1080
        const val DURATION_MS = 20_000L
        const val HTTP_OK = 200
    }
}
