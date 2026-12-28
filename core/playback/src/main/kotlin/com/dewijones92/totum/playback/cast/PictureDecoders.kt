package com.dewijones92.totum.playback.cast

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.view.Surface
import com.dewijones92.totum.common.Diag
import java.io.IOException

/** The phone's own decoder for a picture, started, painting on a surface. */
internal object PictureDecoders {

    fun of(source: MediaFormat, paintsOn: Surface, label: String): MediaCodec {
        val mime = checkNotNull(source.getString(MediaFormat.KEY_MIME)) { "a picture without a kind in $label" }
        val format = asked(source)
        val inside = if (mime == MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION) theHevcIn(format) else null
        val tries = namesFor(mime).map { it to format } +
            inside?.let { hevc -> namesFor(MediaFormat.MIMETYPE_VIDEO_HEVC).map { it to hevc } }.orEmpty()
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

    /** In the order Android prefers: those in hardware come first. */
    private fun namesFor(mime: String): List<String> = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .filter { !it.isEncoder && !it.isAlias }
        .filter { it.supportedTypes.any { type -> type.equals(mime, ignoreCase = true) } }
        .map { it.name }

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

    /** For one packet of a large film. */
    private const val ROOM = 4 * 1024 * 1024
}
