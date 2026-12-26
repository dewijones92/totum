package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.cli.serve.cast.ChromecastPlayer
import com.dewijones92.totum.cli.serve.cast.PiCastTv
import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.cast.piMediaTools
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.PlayRequest
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.playback.cast.CastFormat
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
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.math.abs

internal enum class Way(val label: String) {
    TODAY("today: picture and sound in fMP4 lists"),
    JOINED("TS pieces, each joined by its own ffmpeg when it is asked for"),
    JOINED_FLAGGED("the same, and each piece says that its counters begin again"),
}

@RunWith(Parameterized::class)
class TsBenchTest(name: String) {
    private val way = Way.valueOf(name)

    @Test
    fun `it is timed`() {
        assumeTrue(System.getenv("TOTUM_RECEIVER") != null)
        say("== ${way.name}")
        if (way != Way.TODAY && isUbuntu) say("=> ${way.name} joins: ${runCatching(::joins).getOrElse { "$it" }}")
        val cells = listOf(
            "start" to { timed { load(0) } },
            "kept" to { timed(KEPT) { load(KEPT) } },
            "smooth" to ::smooth,
            "far" to { timed(FAR) { seek(FAR) } },
            "back" to { timed(NEAR) { seek(NEAR) } },
            "pause" to ::pausedAMinute,
            "end" to ::endsOnce,
        ).map { (what, step) ->
            val said = runCatching(step).getOrElse { "❌ $it" }
            say("=> ${way.name} $what: $said")
            said.lineSequence().first().take(CELL)
        }
        control.stop()
        Thread.sleep(SETTLES)
        File(out, "table.md").appendText("| ${way.label} | ${cells.joinToString(" | ")} |\n")
    }

    private fun load(at: Long) {
        title = "${way.name} ${++loads}"
        ended.clear()
        when (way) {
            Way.TODAY -> player.play(
                PlayRequest(asYouTube().uri, host, SoundSettings(), at, picture = true, title = title, cast = asYouTube()),
            )
            else -> control.load("${opened()}/index.m3u8", "application/vnd.apple.mpegurl", title, at, picture = true)
        }
    }

    private fun opened(): String {
        val item = asYouTube().copy(mediaId = "joined-$loads-${System.nanoTime()}")
        val master = checkNotNull(streams.urlFor(tv, item, SoundSettings(), CastFormat.HLS)) { "no list" }
        val work = File(out, "work/${way.name}-$loads").also { it.mkdirs() }
        val name = "${way.name}-$loads-${item.mediaId}"
        lists[name] = TsLive(master, work, way == Way.JOINED_FLAGGED) { say("      $it") }
        return "http://$host:$JOINED_PORT/$name"
    }

    private fun joins(): String {
        val from = opened().replace(host, "127.0.0.1")
        val errors = said("ffmpeg", "-v", "warning", "-i", "$from/index.m3u8", "-t", "120", "-f", "null", "-").lines()
            .filter { it.isNotBlank() }
        val steps = listOf("a" to 0.03, "v" to 0.05).map { (stream, longest) ->
            val times = said(
                "ffprobe", "-v", "quiet", "-select_streams", stream, "-read_intervals", "%+120", "-show_entries",
                "packet=pts_time", "-of", "csv=p=0", "$from/index.m3u8",
            ).lines().mapNotNull { it.trim().trimEnd(',').toDoubleOrNull() }.sorted()
            val gaps = times.zipWithNext { one, next -> next - one }
            val odd = gaps.withIndex().filter { it.value > longest || it.value < TOO_NEAR }
            "$stream: ${times.size} packets from ${times.firstOrNull()}, steps ${gaps.minOrNull()}..${gaps.maxOrNull()}, " +
                "${odd.size} odd ones ${odd.take(4).map { times[it.index] to it.value }}"
        }
        return "${errors.size} warnings ${errors.take(4)}; ${steps.joinToString("; ")}"
    }

    private fun seek(to: Long) = if (way == Way.TODAY) player.seek(to) else control.seek(to)

    private fun place(seen: Seen): Long? =
        seen.positionMs ?: control.reading()?.takeIf { it.playing && !it.isOwnGuess }?.positionMs

    private fun timed(at: Long = 0, step: () -> Unit): String {
        val shot = File(out, "${way.name}-$at-$loads.png".lowercase())
        val from = System.currentTimeMillis()
        step()
        val wanted = at + (if (at == 0L) 1 else 0)..at + ARRIVES
        var seen = receiver.seen()
        var shown = false
        while (!shown) {
            if (System.currentTimeMillis() - from > LIMIT) {
                return "❌ \nwanted ${wanted.first}, got $seen, place ${place(seen)}, ended $ended"
            }
            Thread.sleep(LOOK)
            seen = receiver.seen()
            if (seen.shows != Shows.NOTHING && (place(seen) ?: -1) in wanted) {
                receiver.screenshot(shot)
                shown = Shot(shot).greenIn(LEFT_HALF) >= GREEN
            }
        }
        val took = System.currentTimeMillis() - from
        val first = checkNotNull(place(seen))
        Thread.sleep(MOVES)
        val moved = (place(receiver.seen()) ?: 0) - first
        return when {
            moved !in MOVES / 2..MOVES * 3 -> "❌ stands\nmoved ${moved}ms in ${MOVES}ms from $first"
            ended.isNotEmpty() -> "❌ called ended"
            else -> "✅ %.1f s".format(took / 1000.0) + "\nat $first, length ${control.reading()?.durationMs}"
        }
    }

    private fun smooth(): String {
        val film = File(out, "${way.name}-smooth.${if (isUbuntu) "mkv" else "mp4"}".lowercase())
        val began = System.currentTimeMillis()
        val first = place(receiver.seen()) ?: return "❌ nothing plays"
        if (isUbuntu) {
            said(
                "ffmpeg", "-y", "-loglevel", "error", "-f", "x11grab", "-framerate", "10", "-video_size", "1280x720",
                "-i", wanted("DISPLAY"), "-f", "pulse", "-i", "@DEFAULT_MONITOR@", "-t", "$MINUTE_S",
                "-c:v", "libx264", "-preset", "ultrafast", "-c:a", "pcm_s16le", film.path,
            )
        } else {
            said("adb", "shell", "screenrecord", "--time-limit", "$MINUTE_S", "--bit-rate", "3000000", "/sdcard/s.mp4")
        }
        val behind = System.currentTimeMillis() - began - ((place(receiver.seen()) ?: 0) - first)
        if (!isUbuntu) said("adb", "pull", "/sdcard/s.mp4", film.path)
        val stands = found(film, "-vf", "fps=10,crop=iw/2:ih:iw/2:0,freezedetect=n=0.0005:d=0.25", FROZEN)
        val sound = if (isUbuntu) heard(film) else "sound not recorded here"
        if (!isUbuntu) film.delete()
        val isFine = abs(behind) < BEHIND && ended.isEmpty()
        return "${if (isFine) "✅" else "❌"} ${stands.size} stops, %.1f s\n".format(stands.sum()) +
            "behind by ${behind}ms, picture stood $stands, $sound"
    }

    private fun heard(film: File): String {
        val silent = found(film, "-af", "silencedetect=n=-50dB:d=0.02", SILENT)
        val high = "highpass=f=4000,highpass=f=4000,highpass=f=4000"
        val clicks = said("ffmpeg", "-i", film.path, "-vn", "-af", "$high,volumedetect", "-f", "null", "-").lines()
            .filter { "max_volume" in it || "mean_volume" in it }.map { it.substringAfter("] ") }
        return "silent $silent, above 4 kHz $clicks"
    }

    private fun found(film: File, kind: String, filter: String, what: Regex): List<Double> =
        said("ffmpeg", "-i", film.path, if (kind == "-vf") "-an" else "-vn", kind, filter, "-f", "null", "-").lines()
            .mapNotNull { what.find(it)?.groupValues?.get(1)?.toDoubleOrNull() }

    private fun pausedAMinute(): String {
        control.pause(true)
        Thread.sleep(MOVES)
        val first = control.reading()
        Thread.sleep(MINUTE_S * 1_000L)
        val second = control.reading()
        val from = System.currentTimeMillis()
        control.pause(false)
        val isStill = first?.paused == true && second?.paused == true && abs(second.positionMs - first.positionMs) < 1_000
        val at = second?.positionMs ?: 0
        while (System.currentTimeMillis() - from < LIMIT) {
            val on = control.reading()
            if (on?.playing == true && on.positionMs > at + 1_000) {
                val took = (System.currentTimeMillis() - from - (on.positionMs - at)) / 1000.0
                return "${if (isStill) "✅" else "❌"} +%.1f s\n".format(took) + "$at then ${on.positionMs}"
            }
            Thread.sleep(LOOK)
        }
        return "❌ \nstill $isStill, at $at, then ${control.reading()?.positionMs}, ended $ended"
    }

    private fun endsOnce(): String {
        seek(LAST)
        val from = System.currentTimeMillis()
        while (ended.isEmpty() && System.currentTimeMillis() - from < LIMIT + LENGTH - LAST) Thread.sleep(LOOK)
        Thread.sleep(MOVES)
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
        const val LOOK = 200L
        const val MOVES = 3_000L
        const val SETTLES = 1_500L
        const val BEHIND = 2_500L
        const val MINUTE_S = 60
        const val GREEN = 0.6
        const val TOO_NEAR = 0.01
        const val CELL = 60
        private const val STREAMS = 8099
        private const val JOINED_PORT = 8096
        private val FROZEN = Regex("""freeze_duration: ([\d.]+)""")
        private val SILENT = Regex("""silence_duration: ([\d.]+)""")
        private val isUbuntu = System.getenv("TOTUM_RECEIVER") == "kodi-ubuntu"
        private val host by lazy { wanted("TOTUM_RECEIVER_SEES_US_AT") }
        private val out by lazy { File(wanted("TOTUM_RECEIVER_OUT")).also { it.mkdirs() } }
        private val receiver by lazy { receiverNamed(wanted("TOTUM_RECEIVER")) }
        private val ended = CopyOnWriteArrayList<Boolean>()
        private val lists = ConcurrentHashMap<String, TsLive>()
        private val began = System.currentTimeMillis()
        private var loads = 0
        private var title = ""
        private val tv by lazy { PiCastTv("joined", model = { control.model }) }
        private val streams by lazy {
            PiStreams(ProcessedSound(), "http://$host:$STREAMS", STREAMS, tools = piMediaTools(File(out, "work")))
        }
        private val control by lazy {
            Diag.sink = Diag.Sink { _, tag, message, error -> say("      $tag $message ${error ?: ""}") }
            FileWeb(File(wanted("TOTUM_RECEIVER_MEDIA"), "shapes")).start()
            joinedWeb()
            File(out, "table.md").writeText(
                "| ${receiver.name} | start | kept place 5:00 | 60 s, the picture stood | jump to 8:00 | back to 1:00 | " +
                    "a pause of a minute | one end |\n|---|---|---|---|---|---|---|---|\n",
            )
            receiver.control().also { made -> check(runBlocking { made.reachable() }) { "${made.whyUnreachable}" } }
        }
        private val player by lazy {
            ChromecastPlayer(receiver.name, control, streams).also { control.onEnded = { ended += it } }
        }

        private fun joinedWeb() {
            val server = HttpServer.create(InetSocketAddress(JOINED_PORT), 0)
            server.executor = Executors.newCachedThreadPool()
            server.createContext("/") { exchange ->
                runCatching { answer(exchange) }.onFailure { say("      ts answer failed: $it") }
                exchange.close()
            }
            server.start()
        }

        private fun answer(exchange: HttpExchange) {
            val parts = exchange.requestURI.path.trim('/').split('/')
            val list = lists.getValue(parts.first())
            val isList = parts.last() == "index.m3u8"
            exchange.responseHeaders.add("Content-Type", if (isList) "application/vnd.apple.mpegurl" else "video/mp2t")
            if (exchange.requestMethod == "HEAD") return exchange.sendResponseHeaders(OK, -1)
            val body = if (isList) list.playlist().toByteArray() else list.piece(parts.last().removeSuffix(".ts").toInt())
            exchange.sendResponseHeaders(OK, body.size.toLong())
            exchange.responseBody.write(body)
        }

        private const val OK = 200

        private fun web(path: String) = "http://$host:${FileWeb.PORT}/$path"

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
        fun ways(): List<String> = Way.entries.map { it.name }
    }

    init {
        if (System.getenv("TOTUM_RECEIVER") != null) {
            control
            player
        }
    }
}
