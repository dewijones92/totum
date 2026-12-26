package com.dewijones92.totum.cli.serve.cast.receivers

import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

internal class TsLive(
    private val master: String,
    private val work: File,
    private val flagged: Boolean,
    private val say: (String) -> Unit,
) {
    private class Bytes(val url: String, val first: Long?, val last: Long?)
    private class Span(val bytes: Bytes, val from: Double, val to: Double)
    private class Track(val init: ByteArray, val spans: List<Span>)

    private val http = HttpClient.newHttpClient()
    private val tracks by lazy(::read)
    private val pieces by lazy { grouped(tracks.first.spans) }

    fun playlist(): String {
        val longest = ceil(pieces.maxOf { it.to - it.from }).toInt()
        val head = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-INDEPENDENT-SEGMENTS\n" +
            "#EXT-X-TARGETDURATION:$longest\n#EXT-X-MEDIA-SEQUENCE:0\n"
        return head + pieces.withIndex().joinToString("") { (n, piece) ->
            "#EXTINF:${three(piece.to - piece.from)},\n$n.ts\n"
        } + "#EXT-X-ENDLIST\n"
    }

    @Synchronized
    fun piece(n: Int): ByteArray {
        val piece = pieces[n]
        val began = System.nanoTime()
        val picture = CompletableFuture.supplyAsync { tracks.first.init + got(piece.bytes) }
        val sound = tracks.second.spans.filter { it.to > piece.from - NEAR && it.from < piece.to + NEAR }
            .map { got(it.bytes) }
        val video = File(work, "v$n.mp4").also { it.writeBytes(picture.get()) }
        val audio = File(work, "a$n.mp4").also { file ->
            file.writeBytes(sound.fold(tracks.second.init) { all, one -> all + one })
        }
        val fetched = System.nanoTime()
        val command = joining(video.name, audio.name, piece.from, piece.to)
        File(work, "cpu.sh").appendText("./ffmpeg ${command.joinToString(" ") { "\"$it\"" }} > o.ts\n")
        val process = ProcessBuilder(listOf("ffmpeg") + command).directory(work)
            .redirectError(ProcessBuilder.Redirect.appendTo(File(work, "ffmpeg.log"))).start()
        process.outputStream.close()
        val made = process.inputStream.use { it.readBytes() }
        if (!process.waitFor(LONGEST_S, TimeUnit.SECONDS)) process.destroyForcibly()
        val joined = System.nanoTime()
        say(
            "ts piece $n: ${made.size} bytes, sound parts ${sound.size}, fetched in ${millis(fetched - began)}ms, " +
                "joined in ${millis(joined - fetched)}ms, exit ${process.exitValue()}",
        )
        return made
    }

    private fun joining(video: String, audio: String, from: Double, to: Double) = listOf(
        "-nostdin", "-loglevel", "warning", "-copyts", "-i", video, "-i", audio, "-map", "0:v", "-map", "1:a",
        "-c", "copy", "-bsf:a", "noise=drop='lt(pts*tb,${three(from)})+gte(pts*tb,${three(to)})'",
        "-output_ts_offset", "10", "-muxdelay", "0", "-muxpreload", "0",
        "-mpegts_flags", if (flagged) "+initial_discontinuity" else "+resend_headers", "-f", "mpegts", "pipe:1",
    )

    private fun grouped(spans: List<Span>): List<Span> {
        val made = mutableListOf<Span>()
        spans.forEach { span ->
            val open = made.lastOrNull()?.takeIf { it.to - it.from < PIECE - NEAR && it.bytes.url == span.bytes.url }
            if (open == null) {
                made += span
            } else {
                made[made.lastIndex] =
                    Span(Bytes(span.bytes.url, open.bytes.first, span.bytes.last), open.from, span.to)
            }
        }
        return made
    }

    private fun read(): Pair<Track, Track> {
        val lines = text(master).lines()
        val sound = lines.first { "TYPE=AUDIO" in it }.substringAfter("URI=\"").substringBefore('"')
        val picture = lines.first { it.isNotBlank() && !it.startsWith("#") }
        return track(near(master, picture)) to track(near(master, sound))
    }

    private fun track(list: String): Track {
        var init: Bytes? = null
        var range: Bytes? = null
        var seconds = 0.0
        var at = 0.0
        val spans = mutableListOf<Span>()
        text(list).lines().filter { it.isNotBlank() }.forEach { line ->
            when {
                line.startsWith("#EXT-X-MAP") -> init = ranged(
                    near(list, line.substringAfter("URI=\"").substringBefore('"')),
                    line.substringAfter("BYTERANGE=\"", "").substringBefore('"'),
                )
                line.startsWith("#EXTINF") -> seconds = line.substringAfter(':').substringBefore(',').toDouble()
                line.startsWith("#EXT-X-BYTERANGE") -> range = ranged("", line.substringAfter(':'))
                !line.startsWith("#") -> {
                    spans += Span(Bytes(near(list, line), range?.first, range?.last), at, at + seconds)
                    at += seconds
                    range = null
                }
            }
        }
        say("ts: ${spans.size} parts, $at s in $list")
        return Track(got(checkNotNull(init)), spans)
    }

    private fun ranged(url: String, text: String): Bytes {
        if ('@' !in text) return Bytes(url, null, null)
        val first = text.substringAfter('@').trim().toLong()
        return Bytes(url, first, first + text.substringBefore('@').trim().toLong() - 1)
    }

    private fun got(what: Bytes): ByteArray {
        val request = HttpRequest.newBuilder(URI(what.url))
        if (what.first != null) request.header("Range", "bytes=${what.first}-${what.last}")
        val answer = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray())
        check(answer.statusCode() in OK) { "${answer.statusCode()} for ${what.url}" }
        return answer.body()
    }

    private fun text(url: String) = String(got(Bytes(url, null, null)))

    private fun near(list: String, name: String) = URI(list).resolve(name).toString()

    private fun three(seconds: Double) = String.format(Locale.ROOT, "%.3f", seconds)

    private fun millis(nanos: Long) = nanos / NANOS

    private companion object {
        const val PIECE = 4.0
        const val NEAR = 0.1
        const val LONGEST_S = 5L
        const val NANOS = 1_000_000L
        val OK = 200..206
    }
}
