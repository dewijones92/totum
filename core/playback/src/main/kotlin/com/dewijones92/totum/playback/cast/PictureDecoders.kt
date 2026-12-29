package com.dewijones92.totum.playback.cast

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.safeFfmpegSupports
import java.io.IOException

/** It said it takes the film and then did not. */
internal class DecoderBroke(val name: String, cause: Throwable) :
    IllegalStateException("$name broke down: ${cause.message}", cause)

/**
 * The decoders for one film: Android's own, and the one in the app where Android has none or all of its own broke down.
 * Those that broke down on this film come last from then on.
 */
internal class PictureDecoders {
    private val broken = mutableSetOf<String>()

    private class Choice(val name: String, val start: () -> PictureDecoder)

    /** True when another one may do better: one that breaks down twice is not tried a third time. */
    fun brokeDown(name: String): Boolean = broken.add(name)

    /** Started, and painting on [paintsOn]. */
    fun started(source: MediaFormat, paintsOn: Surface, label: String): PictureDecoder {
        val mime = checkNotNull(source.getString(MediaFormat.KEY_MIME)) { "a picture without a kind in $label" }
        val format = asked(source)
        val inside = if (mime == MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION) theHevcIn(format) else null
        val androids = listOfNotNull(format, inside).flatMap { film ->
            namesFor(film).map { name -> Choice(name) { android(name, source, film, paintsOn) } }
        }
        val tries = (androids + listOfNotNull(bundled(inside ?: format, paintsOn))).sortedBy { it.name in broken }
        var refused: Exception? = null
        for (choice in tries) {
            try {
                return choice.start().also { if (it.name == BUNDLED_FFMPEG) sayWhy(label, mime, androids) }
            } catch (e: IOException) {
                refused = e
            } catch (e: IllegalArgumentException) {
                refused = e
            } catch (e: IllegalStateException) {
                refused = e
            }
            Diag.warn("cast", "dewidebug picture $label: ${choice.name} does not take $mime", refused)
        }
        throw IllegalStateException("this phone decodes no $mime (${tries.size} decoder(s) tried)", refused)
    }

    private fun android(name: String, source: MediaFormat, film: MediaFormat, paintsOn: Surface) =
        AndroidPictureDecoder(MediaCodec.createByCodecName(name).startedWith(film, paintsOn), source)

    private fun sayWhy(label: String, mime: String, androids: List<Choice>) {
        val why = when {
            androids.isEmpty() -> "Android has no decoder for $mime"
            else -> "none of Android's took it (${androids.joinToString { it.name }}; broke down: $broken)"
        }
        Diag.log("cast", "dewidebug picture $label: decoded by ${BUNDLED_FFMPEG}, because $why")
    }

    @OptIn(markerClass = [UnstableApi::class])
    private fun bundled(film: MediaFormat, paintsOn: Surface): Choice? =
        if (safeFfmpegSupports(film.getString(MediaFormat.KEY_MIME).orEmpty())) {
            Choice(BUNDLED_FFMPEG) { BundledPictureDecoder.of(film, paintsOn, ROOM) }
        } else {
            null
        }

    /** Dolby Vision mostly wraps plain HEVC, which a phone without the licence decodes all the same. */
    private fun theHevcIn(format: MediaFormat) = MediaFormat(format).apply {
        setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_VIDEO_HEVC)
        removeKey(MediaFormat.KEY_PROFILE)
        removeKey(MediaFormat.KEY_LEVEL)
    }

    /**
     * In the order Android prefers, which is hardware first, but one that does not say it takes this very film (its
     * size, 10 bits) comes after those that do.
     */
    private fun namesFor(film: MediaFormat): List<String> {
        val mime = film.getString(MediaFormat.KEY_MIME)
        return MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { !it.isEncoder && !it.isAlias }
            .filter { it.supportedTypes.any { type -> type.equals(mime, ignoreCase = true) } }
            .sortedBy { if (it.getCapabilitiesForType(mime).isFormatSupported(film)) 0 else 1 }
            .map { it.name }
    }

    private fun asked(source: MediaFormat) = MediaFormat(source).apply {
        setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        setInteger(MediaFormat.KEY_ALLOW_FRAME_DROP, 0)
        setInteger(MediaFormat.KEY_PRIORITY, 1)
        if (!containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, ROOM)
    }

    private companion object {
        /** For one packet of a large film. */
        const val ROOM = 4 * 1024 * 1024
    }
}
