package com.dewijones92.totum.playback.cast

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.view.Surface
import com.dewijones92.totum.common.Diag
import java.io.IOException

/** It said it takes the film and then did not. */
internal class DecoderBroke(val name: String, cause: Throwable) :
    IllegalStateException("$name broke down: ${cause.message}", cause)

/** The phone's own decoders for one film. Those that broke down on it come last from then on. */
internal class PictureDecoders {
    private val broken = mutableSetOf<String>()

    /** True when another one may do better: one that breaks down twice is not tried a third time. */
    fun brokeDown(name: String): Boolean = broken.add(name)

    /** Started, and painting on [paintsOn]. */
    fun started(source: MediaFormat, paintsOn: Surface, label: String): MediaCodec {
        val mime = checkNotNull(source.getString(MediaFormat.KEY_MIME)) { "a picture without a kind in $label" }
        val format = asked(source)
        val inside = if (mime == MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION) theHevcIn(format) else null
        val tries = namesFor(mime, format).map { it to format } +
            inside?.let { hevc -> namesFor(MediaFormat.MIMETYPE_VIDEO_HEVC, hevc).map { it to hevc } }.orEmpty()
        var refused: Exception? = null
        for ((name, asIts) in tries) {
            try {
                return started(name, asIts, paintsOn)
            } catch (e: IOException) {
                refused = e
            } catch (e: IllegalArgumentException) {
                refused = e
            } catch (e: IllegalStateException) {
                refused = e
            }
            Diag.warn("cast", "dewidebug picture $label: $name does not take $mime", refused)
        }
        throw IllegalStateException("this phone decodes no $mime (${tries.size} decoder(s) tried)", refused)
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
    private fun namesFor(mime: String, film: MediaFormat) = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .filter { !it.isEncoder && !it.isAlias }
        .filter { it.supportedTypes.any { type -> type.equals(mime, ignoreCase = true) } }
        .sortedBy { if (it.getCapabilitiesForType(mime).isFormatSupported(film)) 0 else 1 }
        .map { it.name }
        .sortedBy { it in broken }

    private fun asked(source: MediaFormat) = MediaFormat(source).apply {
        setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        setInteger(MediaFormat.KEY_ALLOW_FRAME_DROP, 0)
        setInteger(MediaFormat.KEY_PRIORITY, 1)
        if (!containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, ROOM)
    }

    private fun started(name: String, format: MediaFormat, paintsOn: Surface): MediaCodec {
        val codec = MediaCodec.createByCodecName(name)
        try {
            codec.configure(format, paintsOn, null, 0)
            codec.start()
        } catch (e: IllegalArgumentException) {
            codec.release()
            throw e
        } catch (e: IllegalStateException) {
            codec.release()
            throw e
        }
        return codec
    }

    private companion object {
        /** For one packet of a large film. */
        const val ROOM = 4 * 1024 * 1024
    }
}
