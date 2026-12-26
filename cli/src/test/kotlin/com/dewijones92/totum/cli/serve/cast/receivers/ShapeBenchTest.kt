package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.cli.serve.cast.ChromecastPlayer
import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.cast.piMediaTools
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.CastRung
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

internal enum class Shape(val label: String, val path: String, val mime: String) {
    TODAY("today: picture and sound in fMP4 lists, by Totum", "", ""),
    WHOLE("a plain MP4 with byte ranges (for comparison)", "whole.mp4", "video/mp4"),
    ONE_FILE("both halves as one fMP4 file with one index and byte ranges", "onefile.mp4", "video/mp4"),
    TS_LIST("a list of TS pieces, picture and sound together", "ts/index.m3u8", "application/vnd.apple.mpegurl"),
    MAP_LIST("a list of fMP4 pieces with the header named before each", "map/index.m3u8", "application/vnd.apple.mpegurl"),
    TS_STREAM("one TS stream without a length, begun again at every jump", "stream.ts", "video/mp2t"),
}

@RunWith(Parameterized::class)
class ShapeBenchTest(name: String) {
    private val shape = Shape.valueOf(name)

    @Test
    fun `it is timed`() {
        assumeTrue(System.getenv("TOTUM_RECEIVER") != null)
        say("== ${shape.name}")
        val cells = listOf(
            "start" to { timed { load(0) } },
            "kept place 5:00" to { timed(KEPT) { load(KEPT) } },
            "jump to 8:00" to { timed(FAR) { seek(FAR) } },
            "back to 1:00" to { timed(NEAR) { seek(NEAR) } },
            "pause and on" to ::pausedAndOn,
            "one end" to ::endsOnce,
        ).map { (what, step) ->
            val said = runCatching(step).getOrElse { "❌ $it" }
            say("=> ${shape.name} $what: $said")
            said.lineSequence().first().take(CELL)
        }
        control.stop()
        Thread.sleep(SETTLES)
        File(out, "table.md").appendText("| ${shape.label} | ${cells.joinToString(" | ")} |\n")
    }

    private fun load(at: Long) {
        title = "${shape.name} ${++loads}"
        ended.clear()
        addMs = 0
        when (shape) {
            Shape.TODAY -> player.play(
                PlayRequest(asYouTube().uri, host, SoundSettings(), at, picture = true, title = title, cast = asYouTube()),
            )
            Shape.TS_STREAM -> {
                addMs = at
                control.load("${web("stream.ts")}?from=$at", shape.mime, title, 0, picture = true)
            }
            else -> control.load(web(shape.path), shape.mime, title, at, picture = true)
        }
    }

    private fun seek(to: Long) = when (shape) {
        Shape.TODAY -> player.seek(to)
        Shape.TS_STREAM -> load(to)
        else -> control.seek(to)
    }

    private fun place(seen: Seen): Long? =
        (seen.positionMs ?: control.reading()?.takeIf { it.playing && !it.isOwnGuess }?.positionMs)?.plus(addMs)

    private fun timed(at: Long = 0, step: () -> Unit): String {
        val shot = File(out, "${shape.name}-$at-$loads.png".lowercase())
        val from = System.currentTimeMillis()
        step()
        val wanted = at + (if (at == 0L) 1 else 0)..at + ARRIVES
        var seen = receiver.seen()
        var shown = false
        while (!shown) {
            if (System.currentTimeMillis() - from > LIMIT) {
                return "❌ \nwanted ${wanted.first}, got $seen, place ${place(seen)}, control ${control.reading()?.positionMs}, ended $ended"
            }
            Thread.sleep(LOOK)
            seen = receiver.seen()
            if (seen.shows != Shows.NOTHING && (place(seen) ?: -1) in wanted) {
                receiver.screenshot(shot)
                shown = Shot(shot).greenOnTheLeft() >= GREEN
            }
        }
        val took = System.currentTimeMillis() - from
        val first = checkNotNull(place(seen))
        Thread.sleep(MOVES)
        val later = File(shot.path.replace(".png", "-later.png")).also(receiver::screenshot)
        val moved = (place(receiver.seen()) ?: 0) - first
        val changed = Shot(shot).changedOnTheRight(Shot(later))
        return when {
            moved !in MOVES / 2..MOVES * 3 -> "❌ stands\nmoved ${moved}ms in ${MOVES}ms from $first"
            changed < CHANGED -> "❌ stands still\nchanged $changed"
            ended.isNotEmpty() -> "❌ called ended"
            else -> "✅ %.1f s".format(took / 1000.0) + "\nat $first, length ${control.reading()?.durationMs}"
        }
    }

    private fun pausedAndOn(): String {
        control.pause(true)
        Thread.sleep(PAUSES)
        val first = control.reading()
        Thread.sleep(PAUSES)
        val second = control.reading()
        control.pause(false)
        Thread.sleep(PAUSES)
        val on = control.reading()
        val still = first?.paused == true && second?.paused == true && second.positionMs - first.positionMs in -SECOND..SECOND
        val goesOn = on?.playing == true && on.positionMs > (second?.positionMs ?: Long.MAX_VALUE)
        return "${if (still && goesOn) "✅" else "❌"} \n${listOf(first, second, on).map { it?.positionMs to it?.paused }}"
    }

    private fun endsOnce(): String {
        seek(LAST)
        val from = System.currentTimeMillis()
        while (ended.isEmpty() && System.currentTimeMillis() - from < LIMIT + LENGTH - LAST) Thread.sleep(LOOK)
        Thread.sleep(PAUSES)
        return "${if (ended.toList() == listOf(false)) "✅" else "❌"} \n$ended after ${System.currentTimeMillis() - from}ms"
    }

    companion object {
        const val KEPT = 300_000L
        const val FAR = 480_000L
        const val NEAR = 60_000L
        const val LAST = 592_000L
        const val LENGTH = 600_000L
        const val ARRIVES = 30_000L
        const val LIMIT = 30_000L
        const val SECOND = 1_000L
        const val LOOK = 200L
        const val MOVES = 3_000L
        const val PAUSES = 2_500L
        const val SETTLES = 1_500L
        const val GREEN = 0.6
        const val CHANGED = 0.02
        const val CELL = 60
        private const val STREAMS = 8099
        private val host by lazy { wanted("TOTUM_RECEIVER_SEES_US_AT") }
        private val out by lazy { File(wanted("TOTUM_RECEIVER_OUT")).also { it.mkdirs() } }
        private val receiver by lazy { receiverNamed(wanted("TOTUM_RECEIVER")) }
        private val ended = CopyOnWriteArrayList<Boolean>()
        private val began = System.currentTimeMillis()
        private var loads = 0
        private var title = ""
        private var addMs = 0L
        private val control by lazy {
            Diag.sink = Diag.Sink { _, tag, message, error -> say("      $tag $message ${error ?: ""}") }
            SlowWeb(File(wanted("TOTUM_RECEIVER_MEDIA"), "shapes")).start()
            File(out, "table.md").writeText(
                "| ${receiver.name} | start | kept place 5:00 | jump to 8:00 | back to 1:00 | pause and on | one end |\n" +
                    "|---|---|---|---|---|---|---|\n",
            )
            receiver.control().also { made -> check(runBlocking { made.reachable() }) { "${made.whyUnreachable}" } }
        }
        private val player by lazy {
            val streams = PiStreams(ProcessedSound(), "http://$host:$STREAMS", STREAMS, tools = piMediaTools(File(out, "work")))
            ChromecastPlayer(receiver.name, control, streams).also { control.onEnded = { ended += it } }
        }

        private fun web(path: String) = "http://$host:${SlowWeb.PORT}/$path"

        private fun asYouTube() = CastItem(
            "youtube",
            web("googlevideo.com/picture.mp4"),
            separateAudioUrl = web("googlevideo.com/sound.m4a"),
            ladder = listOf(CastRung(web("googlevideo.com/picture.mp4"), 720, "avc1.64001f")),
            durationMs = LENGTH,
        )

        private fun say(line: String) = synchronized(ended) {
            File(out, "report.txt").appendText("%6.1f %s\n".format((System.currentTimeMillis() - began) / 1000.0, line))
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun shapes(): List<String> = Shape.entries.map { it.name }
    }

    init {
        if (System.getenv("TOTUM_RECEIVER") != null) {
            control
            player
        }
    }
}

private class SlowWeb(private val folder: File) {
    private val server = HttpServer.create(InetSocketAddress(PORT), 0)

    fun start() {
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange -> runCatching { answer(exchange) }.also { exchange.close() } }
        server.start()
    }

    private fun answer(exchange: HttpExchange) {
        Thread.sleep(FAR_AWAY_MS)
        val path = exchange.requestURI.path.trimStart('/').removePrefix("googlevideo.com/")
        if (path == "stream.ts") return streams(exchange, exchange.requestURI.query.removePrefix("from=").toLong())
        val file = File(folder, path)
        if (!file.isFile) return exchange.sendResponseHeaders(NOT_FOUND, -1)
        val range = exchange.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.split('-')
        RandomAccessFile(file, "r").use { source ->
            val first = range?.first()?.toLongOrNull() ?: 0
            val last = minOf(range?.getOrNull(1)?.toLongOrNull() ?: Long.MAX_VALUE, source.length() - 1)
            val length = last - first + 1
            if (range != null) exchange.responseHeaders.add("Content-Range", "bytes $first-$last/${source.length()}")
            exchange.responseHeaders.add("Accept-Ranges", "bytes")
            exchange.responseHeaders.add("Content-Type", TYPES[file.extension] ?: "application/octet-stream")
            val status = if (range == null) OK else PARTIAL
            if (exchange.requestMethod == "HEAD") {
                exchange.responseHeaders.add("Content-Length", "$length")
                return exchange.sendResponseHeaders(status, -1)
            }
            exchange.sendResponseHeaders(status, length)
            source.seek(first)
            val buffer = ByteArray(BUFFER)
            var left = length
            while (left > 0) {
                val read = source.read(buffer, 0, minOf(left, BUFFER.toLong()).toInt())
                if (read < 0) return
                exchange.responseBody.write(buffer, 0, read)
                Thread.sleep(PER_BUFFER_MS)
                left -= read
            }
        }
    }

    private fun streams(exchange: HttpExchange, fromMs: Long) {
        exchange.responseHeaders.add("Content-Type", "video/mp2t")
        if (exchange.requestMethod == "HEAD") return exchange.sendResponseHeaders(OK, -1)
        exchange.sendResponseHeaders(OK, 0)
        val from = "${fromMs / 1000}"
        val ours = "http://127.0.0.1:$PORT"
        val ffmpeg = ProcessBuilder(
            "ffmpeg", "-loglevel", "error", "-ss", from, "-i", "$ours/picture.mp4", "-ss", from, "-i", "$ours/sound.m4a",
            "-map", "0:v", "-map", "1:a", "-c", "copy", "-f", "mpegts", "pipe:1",
        ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            ffmpeg.inputStream.copyTo(exchange.responseBody)
        } finally {
            ffmpeg.destroyForcibly()
        }
    }

    companion object {
        const val PORT = 8097
        private const val FAR_AWAY_MS = 100L
        private const val PER_BUFFER_MS = 15L
        private const val BUFFER = 65_536
        private const val OK = 200
        private const val PARTIAL = 206
        private const val NOT_FOUND = 404
        private val TYPES = mapOf(
            "m3u8" to "application/vnd.apple.mpegurl",
            "ts" to "video/mp2t",
            "m4a" to "audio/mp4",
            "mp4" to "video/mp4",
            "m4s" to "video/mp4",
        )
    }
}
