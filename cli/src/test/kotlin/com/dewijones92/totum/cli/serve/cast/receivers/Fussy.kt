package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.math.abs

/** What a stand-in for a device plays, in ffprobe's words. It fetches what it is given, looks, and refuses the rest. */
internal class Taste(
    val name: String,
    val files: Set<String>,
    val pictures: Set<String>,
    val sounds: Set<String>,
    val reads: CastFormat = CastFormat.HLS,
) {
    override fun toString(): String = name
}

internal class Looked(val file: String, val picture: String?, val sound: String?, val soundPerSecond: Long) {
    override fun toString(): String = "$file with ${picture ?: "no picture"} and ${sound ?: "no sound"}"

    companion object {
        fun at(url: String): Looked {
            val told = said("ffprobe", "-v", "error", "-show_format", "-show_streams", "-of", "json", url)
            val all = runCatching { Json.parseToJsonElement(told).jsonObject }
                .getOrElse { error("ffprobe says of $url: $told") }
            val streams = all["streams"]?.jsonArray.orEmpty().map { it.jsonObject }
            val picture = streams.firstOrNull { it.said("codec_type") == "video" }
            val sound = streams.firstOrNull { it.said("codec_type") == "audio" }
            val rate = sound?.said("sample_rate")?.toLongOrNull() ?: 0
            val channels = sound?.said("channels")?.toLongOrNull() ?: 0
            return Looked(
                all["format"]?.jsonObject?.said("format_name").orEmpty(),
                picture?.said("codec_name")?.plus(if ("p10" in picture.said("pix_fmt").orEmpty()) "-10" else ""),
                sound?.said("codec_name"),
                rate * channels,
            )
        }

        private fun JsonObject.said(name: String): String? = get(name)?.jsonPrimitive?.contentOrNull
    }
}

/** The whole of what was accepted, decoded: does the picture move, is there a sound, are both as long as the file? */
internal object Watched {
    private val SEES = arrayOf("-map", "0:v:0", "-vf", "freezedetect=n=0.001:d=1.5")
    private val HEARS = arrayOf("-map", "0:a:0", "-af", "volumedetect")
    private const val SILENT_BELOW_DB = -50.0
    private const val FRAMES_A_SECOND = 25.0

    fun whatIsWrong(url: String, looked: Looked, seconds: Double, slack: Double = 1.0): String? {
        val told = decoded(url, looked)
        fun last(pattern: String) = Regex(pattern).findAll(told).lastOrNull()?.groupValues?.get(1)?.toDouble()
        val soundS = last("""n_samples: (\d+)""").orZero() / looked.soundPerSecond.coerceAtLeast(1)
        val wrongSound = wrongSound(looked, last("""mean_volume: (-?[\d.]+) dB"""), soundS, seconds, slack)
        val pictureS = last("""(?m)^frame=(\d+)""").orZero() / FRAMES_A_SECOND
        return when {
            wrongSound != null -> wrongSound
            looked.picture == null -> null
            "freeze_start" in told -> "the picture stands still"
            abs(pictureS - seconds) > slack -> "${"%.1f".format(pictureS)}s of picture, not ${seconds}s"
            else -> null
        }
    }

    private fun wrongSound(looked: Looked, loudness: Double?, soundS: Double, seconds: Double, slack: Double) = when {
        looked.sound == null -> "there is no sound"
        loudness == null || loudness < SILENT_BELOW_DB -> "the sound is silent: ${loudness ?: "none decoded"} dB"
        abs(soundS - seconds) > slack -> "${"%.1f".format(soundS)}s of sound, not ${seconds}s"
        else -> null
    }

    private fun decoded(url: String, looked: Looked): String {
        val sees = if (looked.picture == null) emptyArray() else SEES
        val hears = if (looked.sound == null) emptyArray() else HEARS
        return said(
            "ffmpeg", "-hide_banner", "-nostdin", "-nostats", "-i", url, *sees, *hears,
            "-progress", "pipe:1", "-f", "null", "-",
        )
    }

    private fun Double?.orZero(): Double = this ?: 0.0
}

internal class FussyReceiver(private val taste: Taste) : CastControl {

    @Volatile var plays: Pair<String, Looked>? = null
        private set

    val refused: MutableList<String> = CopyOnWriteArrayList()

    @Volatile private var loadedAtMs = 0L

    @Volatile private var given = 0

    override var onEnded: (failed: Boolean) -> Unit = {}
    override var onLost: (reason: String) -> Unit = {}
    override val format: CastFormat get() = taste.reads
    override val showsPictures: Boolean get() = taste.pictures.isNotEmpty()

    @Volatile override var whyFailed: WhyItFailed? = null
        private set

    override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) {
        val mine = ++given
        plays = null
        whyFailed = null
        thread(name = "fussy", isDaemon = true) {
            val looked = Looked.at(url)
            val why = when {
                looked.file.split(',').none { it in taste.files } -> "it does not read ${looked.file}"
                looked.picture != null && looked.picture !in taste.pictures -> "it does not show ${looked.picture}"
                looked.sound != null && looked.sound !in taste.sounds -> "it does not play ${looked.sound}"
                else -> null
            }
            if (mine != given) return@thread
            if (why == null) {
                loadedAtMs = System.currentTimeMillis()
                plays = url to looked
            } else {
                refused += "$looked: $why"
                whyFailed = WhyItFailed(why, reason = Reason.CANNOT_PLAY_THIS_FORMAT)
                onEnded(true)
            }
        }
    }

    override fun reading(): CastReading? = plays?.let {
        val now = System.currentTimeMillis()
        CastReading(now - loadedAtMs, null, playing = true, atMs = now)
    }

    override fun stop() {
        given++
        plays = null
    }

    override fun pause(paused: Boolean) = Unit
    override fun seek(positionMs: Long) = Unit
    override fun volume(percent: Int) = Unit
    override fun volumePercent(): Int? = null
    override fun release() = Unit
    override suspend fun reachable(): Boolean = true
}
