package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.playback.cast.ConvertPlan
import com.dewijones92.totum.playback.cast.ConvertSink
import com.dewijones92.totum.playback.cast.PictureEngine
import com.dewijones92.totum.playback.cast.PictureEngines
import com.dewijones92.totum.playback.cast.PictureProbe
import com.dewijones92.totum.playback.cast.Stills
import com.dewijones92.totum.playback.cast.UNKNOWN_US
import java.io.InputStream

/** Stands in for the codecs of a phone, only in tests: the Pi itself never converts a picture. */
internal object FfmpegPictures : PictureEngines {
    override fun open(mediaId: String, source: String, label: String): PictureEngine = FfmpegPictureEngine(source)
}

private class FfmpegPictureEngine(private val source: String) : PictureEngine {
    private val isStill = Stills.typeOf(source) != null
    private val fps = if (isStill) 1 else FILM_FPS

    override val summary: String get() = "ffmpeg, for a test"

    override fun probe(): PictureProbe {
        val told = said(
            "ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries",
            "stream=codec_name,width,height:format=duration", "-of", "default=noprint_wrappers=1", source,
        ).lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=').trim() }
        return PictureProbe(
            "video/${told["codec_name"]}",
            told.getValue("width").toInt(),
            told.getValue("height").toInt(),
            told["duration"]?.toDoubleOrNull()?.takeUnless { isStill }?.let { (it * MICROS).toLong() } ?: UNKNOWN_US,
        )
    }

    override fun convert(plan: ConvertPlan, sink: ConvertSink) {
        val keys = fps * PIECE_S
        val from = if (isStill) listOf("-loop", "1", "-framerate", "1") else listOf("-ss", "${plan.startUs / MICROS}")
        val command = listOf("ffmpeg", "-hide_banner", "-nostdin", "-loglevel", "error") + from + listOf(
            "-i", source, "-map", "0:v:0", "-t", "${(plan.endUs - plan.startUs) / MICROS}",
            "-vf", "scale=${plan.shape.width}:${plan.shape.height},fps=$fps,format=yuv420p",
            "-c:v", "libx264", "-preset", "ultrafast", "-bf", "0", "-b:v", "${plan.shape.kbps}k",
            "-x264-params", "aud=1:slices=1:scenecut=0:keyint=$keys:min-keyint=$keys", "-f", "h264", "pipe:1",
        )
        val process = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            process.inputStream.buffered().use { read(it, plan, sink) }
        } finally {
            process.destroyForcibly()
        }
    }

    private fun read(from: InputStream, plan: ConvertPlan, sink: ConvertSink) {
        picturesIn(from).forEachIndexed { number, picture ->
            if (sink.stale()) return
            val isKey = kindsIn(picture).any { it == KEY }
            sink.picture(plan.startUs + number * MICROS.toLong() / fps, isKey, picture)
            sink.waitWhileAhead()
        }
    }

    override fun close() = Unit

    private companion object {
        const val FILM_FPS = 25
        const val PIECE_S = 4
        const val MICROS = 1_000_000.0
        const val KEY = 5
        const val DELIMITER = 9
        const val CHUNK = 65_536
        const val KIND = 0x1F

        /** Every picture begins with a delimiter, because x264 is asked for them. */
        fun picturesIn(from: InputStream): Sequence<ByteArray> = sequence {
            var held = ByteArray(0)
            val chunk = ByteArray(CHUNK)
            while (true) {
                val read = from.read(chunk)
                if (read < 0) break
                held += chunk.copyOf(read)
                val starts = delimitersIn(held)
                starts.zipWithNext().forEach { (start, end) -> yield(held.copyOfRange(start, end)) }
                starts.lastOrNull()?.let { held = held.copyOfRange(it, held.size) }
            }
            if (held.isNotEmpty()) yield(held)
        }

        fun delimitersIn(bytes: ByteArray): List<Int> =
            startsIn(bytes).filter { bytes[it + 3].toInt() and KIND == DELIMITER }
                .map { if (it > 0 && bytes[it - 1] == ZERO) it - 1 else it }

        fun kindsIn(picture: ByteArray): List<Int> = startsIn(picture).map { picture[it + 3].toInt() and KIND }

        fun startsIn(bytes: ByteArray): List<Int> = (0 until bytes.size - 3).filter {
            bytes[it] == ZERO && bytes[it + 1] == ZERO && bytes[it + 2] == ONE
        }

        const val ZERO: Byte = 0
        const val ONE: Byte = 1
    }
}
