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

class ScratchWaysTest {

    private class Seen(val time: Int, val picture: String, val sound: String) {
        override fun toString() = "$time s picture=$picture sound=$sound"
    }

    private fun rpc(method: String, params: String = "{}"): JsonObject = Json.parseToJsonElement(
        JdkUpnpHttp().post(
            "http://127.0.0.1:${System.getenv("TOTUM_KODI_RPC_PORT") ?: "8080"}/jsonrpc",
            mapOf("Content-Type" to "application/json"),
            """{"jsonrpc":"2.0","id":1,"method":"$method","params":$params}""",
        ).body,
    ).jsonObject

    private fun kodi(): Seen {
        val labels = listOf(
            "Player.Time(hh:mm:ss)",
            "VideoPlayer.VideoCodec",
            "VideoPlayer.AudioCodec",
            "MusicPlayer.Codec",
        )
        val asked = labels.joinToString(",", "{\"labels\":[", "]}") { "\"$it\"" }
        val said = rpc("XBMC.GetInfoLabels", asked).getValue("result").jsonObject
        val told = labels.map { said[it]?.jsonPrimitive?.contentOrNull.orEmpty() }
        val time = told[0].split(':').mapNotNull { it.toIntOrNull() }.fold(0) { sum, part -> sum * 60 + part }
        return Seen(time, told[1], told[2] + told[3])
    }

    private fun player(): String? =
        rpc("Player.GetActivePlayers")["result"]?.jsonArray?.firstOrNull()?.jsonObject?.let {
            "${it["playerid"]?.jsonPrimitive?.contentOrNull}"
        }

    private fun arrives(place: IntRange): String {
        val from = System.currentTimeMillis()
        var last = kodi()
        while (System.currentTimeMillis() - from < 15_000) {
            last = kodi()
            if (last.time in place && player() != null) {
                val at = last.time
                val took = System.currentTimeMillis() - from
                Thread.sleep(3_500)
                last = kodi()
                return if (last.time in at + 2..at + 7) "ok ${took}ms" else "STANDS at $last (was $at)"
            }
            Thread.sleep(200)
        }
        return "BAD $last player=${player()}"
    }

    @Test
    fun `every way to send it`() {
        assumeTrue(System.getenv("TOTUM_WAYS") == "1")
        out.mkdirs()
        Diag.sink = Diag.Sink { _, tag, message, error -> say("      $tag $message ${error ?: ""}") }
        val gets = AtomicInteger()
        val server = files(File(media, "ways"), 8098, gets)
        val control = DlnaControl(checkNotNull(System.getenv("TOTUM_KODI_DESCRIPTION")), "Kodi")
        val ended = mutableListOf<Boolean>()
        control.onEnded = { ended += it }
        check(runBlocking { control.reachable() })
        val songs = listOf("song.m4a", "song.mp3", "fs/a.m3u8", "fs/again.m3u8", "ad/a.m3u8", "ts/a.m3u8", "film.mp4")
        val films = listOf(
            "film.mp4", "frag.mp4", "vp9.webm", "today.m3u8", "again.m3u8", "ts-ts.m3u8", "ts-adts.m3u8",
        )
        val ways = songs.map { it to false } + films.map { it to true }
        for ((way, picture) in ways) {
            val name = "${if (picture) "film" else "song"} ${way.padEnd(14)}"
            fun load(at: Long) {
                ended.clear()
                control.load("http://$host:8098/$way", typeOf(way), way, at, picture)
            }
            say("== $name")
            gets.set(0)
            val results = listOf(
                "start" to {
                    load(0)
                    arrives(1..6).also { shot("$name start".replace('/', '-')) }
                },
                "kept place" to {
                    load(20_000)
                    arrives(20..26)
                },
                "our seek" to {
                    control.seek(8_000)
                    arrives(8..14).also { shot("$name seek".replace('/', '-')) }
                },
                "Kodi's own seek" to {
                    val id = player()
                    if (id != null) rpc("Player.Seek", """{"playerid":$id,"value":{"time":{"seconds":30}}}""")
                    arrives(30..36)
                },
            ).map { (what, trial) -> what to runCatching(trial).getOrElse { "failed: $it" } }
            say("=> $name " + results.joinToString(" | ") { "${it.first}: ${it.second}" } + " | ${kodi()} gets=$gets ended=$ended")
            control.stop()
            Thread.sleep(1_500)
        }
        server.stop(0)
    }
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
        for (item in listOf(song, film)) {
            fun load(at: Long) {
                ended.clear()
                tvs.expect(item.mediaId, PiCastTv("TV", { CastScreen.of(control.model) }) { control.model })
                val url = checkNotNull(server.urlFor(item, control.format))
                control.load(url, CastFormat.mimeOf(url, control.format), item.mediaId, at, server.sendsPicture(url))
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
