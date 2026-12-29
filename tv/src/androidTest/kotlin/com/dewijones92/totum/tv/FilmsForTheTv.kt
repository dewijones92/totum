package com.dewijones92.totum.tv

import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.HttpReply

internal class FilmForTheTv(val file: String) {
    private val parts = file.split('.')
    private val shows = PICTURES.getValue(parts[0])

    val picture: String get() = shows.first
    val bits: Int get() = shows.second
    val sound: String = SOUNDS.getValue(parts[1])
    val container: String = CONTAINERS.getValue(parts[2])
    val bytes: ByteArray by lazy { assets.open("$FOLDER/$file").use { it.readBytes() } }

    override fun toString(): String = file

    companion object {
        private const val FOLDER = "films"
        private const val HOW_MANY = 25
        private val assets get() = InstrumentationRegistry.getInstrumentation().context.assets

        private val PICTURES = mapOf(
            "h264" to ("video/avc" to 8),
            "h264ten" to ("video/avc" to 10),
            "hevc" to ("video/hevc" to 8),
            "hevcten" to ("video/hevc" to 10),
            "vp8" to ("video/x-vnd.on2.vp8" to 8),
            "vp9" to ("video/x-vnd.on2.vp9" to 8),
            "av1" to ("video/av01" to 8),
            "mpeg2" to ("video/mpeg2" to 8),
            "xvid" to ("video/mp4v-es" to 8),
        )
        private val SOUNDS = mapOf(
            "aac" to "audio/mp4a-latm",
            "ac3" to "audio/ac3",
            "alac" to "audio/alac",
            "dts" to "audio/vnd.dts",
            "eac3" to "audio/eac3",
            "flac" to "audio/flac",
            "mp2" to "audio/mpeg-L2",
            "mp3" to "audio/mpeg",
            "opus" to "audio/opus",
            "pcm" to "audio/raw",
            "truehd" to "audio/true-hd",
            "vorbis" to "audio/vorbis",
        )
        private val CONTAINERS = mapOf(
            "avi" to "video/x-msvideo",
            "flv" to "video/x-flv",
            "mkv" to "video/x-matroska",
            "mp4" to "video/mp4",
            "mpg" to "video/mpeg",
            "ts" to "video/mp2t",
            "webm" to "video/webm",
        )

        fun all(): List<FilmForTheTv> = assets.list(FOLDER).orEmpty().sorted().map(::FilmForTheTv).also {
            check(it.size == HOW_MANY) { "${it.size} films, not $HOW_MANY: tools/formats/make-tv-clips.sh makes them" }
        }

        fun reply(path: String): HttpReply {
            val film = all().firstOrNull { path == "/$it" }
                ?: return HttpReply.Bytes(Http.NOT_FOUND, "text/plain", ByteArray(0))
            return HttpReply.Bytes(Http.OK, film.container, film.bytes)
        }
    }
}

internal enum class Shows { RED, BLUE, NEITHER }

internal fun onTheScreen(): Shows {
    val picture = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return Shows.NEITHER
    val colour = picture.getPixel(picture.width / 2, picture.height / 4)
    picture.recycle()
    val (red, blue) = Color.red(colour) to Color.blue(colour)
    return when {
        red > BRIGHT && blue < DARK -> Shows.RED
        blue > BRIGHT && red < DARK -> Shows.BLUE
        else -> Shows.NEITHER
    }
}

internal fun <T> forEachTelling(all: List<T>, state: () -> Any?, check: (T) -> Unit) {
    val wrong = all.mapNotNull { one ->
        try {
            check(one)
            null
        } catch (e: AssertionError) {
            "$one: ${e.message} [${state()}]"
        }
    }
    if (wrong.isNotEmpty()) throw AssertionError("${wrong.size} of ${all.size}:\n${wrong.joinToString("\n")}")
}

private const val BRIGHT = 150
private const val DARK = 90
