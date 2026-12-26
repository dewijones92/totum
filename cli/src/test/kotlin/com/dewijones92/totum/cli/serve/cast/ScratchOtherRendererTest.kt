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
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

private val out = File(System.getenv("TOTUM_KODI_OUT") ?: "out")
private val media = File(System.getenv("TOTUM_KODI_MEDIA") ?: "media")
private val host = System.getenv("TOTUM_KODI_IP") ?: "10.0.2.2"
private val began = System.currentTimeMillis()

private fun say(line: String) = synchronized(out) {
    File(out, "report.txt").appendText("%6.1f %s\n".format((System.currentTimeMillis() - began) / 1000.0, line))
}

private fun shot(name: String) {
    runCatching {
        val p = ProcessBuilder("sh", "-c", "adb exec-out screencap -p > '${File(out, "$name.png").path}'").start()
        p.waitFor()
    }
}

private fun files(folder: File, port: Int, gets: AtomicInteger): HttpServer {
    val server = HttpServer.create(InetSocketAddress(port), 0)
    server.executor = Executors.newCachedThreadPool()
    server.createContext("/") { exchange ->
        val file = File(folder, exchange.requestURI.path.trimStart('/').removePrefix("googlevideo.com/"))
        val head = exchange.requestMethod == "HEAD"
        if (!file.isFile) {
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
            return@createContext
        }
        gets.incrementAndGet()
        val range = exchange.requestHeaders.getFirst("Range")
        val asked = range?.removePrefix("bytes=").orEmpty().split('-')
        val size = file.length()
        val first = asked.first().toLongOrNull() ?: 0
        val last = (asked.getOrNull(1)?.toLongOrNull() ?: (size - 1)).coerceAtMost(size - 1)
        if (range != null) exchange.responseHeaders.add("Content-Range", "bytes $first-$last/$size")
        exchange.responseHeaders.add("Accept-Ranges", "bytes")
        exchange.responseHeaders.add("Content-Type", typeOf(file.name))
        val length = last - first + 1
        if (head) exchange.responseHeaders.add("Content-Length", "$length")
        exchange.sendResponseHeaders(if (range != null) 206 else 200, if (head) -1 else length)
        runCatching {
            if (!head) {
                exchange.responseBody.use { to ->
                    file.inputStream().use { from ->
                        from.skip(first)
                        val buffer = ByteArray(65536)
                        var left = length
                        while (left > 0) {
                            val n = from.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                            if (n < 0) break
                            to.write(buffer, 0, n)
                            left -= n
                        }
                    }
                }
            }
        }
        exchange.close()
    }
    server.start()
    return server
}

private fun typeOf(name: String) = when (name.substringAfterLast('.')) {
    "m3u8" -> CastFormat.HLS_MIME
    "ts" -> "video/mp2t"
    "aac" -> "audio/aac"
    "m4a" -> "audio/mp4"
    "mp3" -> "audio/mpeg"
    "webm" -> "video/webm"
    else -> "video/mp4"
}

class ScratchOtherRendererTest {

    @Test
    fun `what today's app sends`() {
        assumeTrue(System.getenv("TOTUM_OTHER") == "1")
        out.mkdirs()
        val asked = AtomicInteger()
        Diag.sink = Diag.Sink { _, tag, message, error ->
            if (" GET " in message) asked.incrementAndGet()
            say("      $tag $message ${error ?: ""}")
        }
        val web = files(media, 8097, AtomicInteger())
        val tvs = PiCastTvs()
        val server = CastStreamServer(
            engines = { request ->
                FfmpegAudioEngine(request.label, request.source, SoundSettings(), null, ProcessedSound())
            },
            skipSilence = { false },
            host = PiCastHost("http://$host:8099"),
            tvs = tvs,
            tools = piMediaTools(File(out, "work").also { it.mkdirs() }),
            port = 8099,
        )
        val control = DlnaControl(checkNotNull(System.getenv("TOTUM_KODI_DESCRIPTION")), "TV")
        val ended = mutableListOf<Boolean>()
        control.onEnded = { ended += it }
        check(runBlocking { control.reachable() })
        say("   format=${control.format} model=${control.model}")
        val where = "http://127.0.0.1:8097/googlevideo.com"
        val song = CastItem("song", File(media, "song.m4a").absolutePath)
        val film = CastItem(
            "film",
            "$where/apart-picture.mp4",
            separateAudioUrl = "$where/apart-sound.m4a",
            ladder = listOf(CastRung("$where/apart-picture.mp4", 720, "avc1.64001f")),
            durationMs = 40_000,
        )
        fun reading() = control.reading()?.let { "${it.positionMs}ms of ${it.durationMs} playing=${it.playing}" }
        fun arrives(place: LongRange): String {
            val from = System.currentTimeMillis()
            while (System.currentTimeMillis() - from < 20_000) {
                val now = control.reading()
                if (now != null && now.playing && now.positionMs in place) {
                    val took = System.currentTimeMillis() - from
                    Thread.sleep(4_000)
                    val moved = (control.reading()?.positionMs ?: 0) - now.positionMs
                    return if (moved in 2_000..7_000) "ok ${took}ms" else "STANDS (moved ${moved}ms) ${reading()}"
                }
                Thread.sleep(200)
            }
            return "BAD ${reading()}"
        }
        val own = CastItem("own-film", File(media, "video.mp4").absolutePath)
        for (item in listOf(own, song, film)) {
            fun load(at: Long) {
                ended.clear()
                tvs.expect(item.mediaId, PiCastTv("TV", { CastScreen.of(control.model) }) { control.model })
                val url = checkNotNull(server.urlFor(item, control.format))
                control.send(server, url, item.mediaId, at)
            }
            say("== ${item.mediaId}")
            asked.set(0)
            val results = listOf(
                "start" to {
                    load(0)
                    arrives(1_000L..8_000L).also { shot("${item.mediaId}-start") }
                },
                "kept place" to {
                    load(12_000)
                    arrives(12_000L..19_000L)
                },
                "seek" to {
                    control.seek(5_000)
                    Thread.sleep(1_200)
                    arrives(5_000L..11_000L).also { shot("${item.mediaId}-seek") }
                },
                "pause and on" to {
                    control.pause(true)
                    Thread.sleep(3_000)
                    val paused = control.reading()?.paused
                    val at = control.reading()?.positionMs ?: 0
                    control.pause(false)
                    Thread.sleep(1_200)
                    "paused=$paused " + arrives(at..at + 7_000)
                },
                "end" to {
                    control.seek(26_000)
                    val from = System.currentTimeMillis()
                    while (ended.isEmpty() && System.currentTimeMillis() - from < 25_000) Thread.sleep(300)
                    "ended=$ended after ${System.currentTimeMillis() - from}ms"
                },
            ).map { (what, trial) -> what to runCatching(trial).getOrElse { "failed: $it" } }
            say("=> ${item.mediaId} " + results.joinToString(" | ") { "${it.first}: ${it.second}" } + " | pieces asked=$asked")
            control.stop()
            Thread.sleep(1_500)
        }
        server.stopAll()
        web.stop(0)
    }
}
