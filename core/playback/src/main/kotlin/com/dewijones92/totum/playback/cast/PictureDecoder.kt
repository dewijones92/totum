package com.dewijones92.totum.playback.cast

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.BundledFilmDecoder

/** [settle] is called once: with true the picture is painted, with false it is thrown away. */
internal class DecodedPicture(val timeUs: Long, val light: PictureLight, val settle: (Boolean) -> Unit)

/** Paints on the surface it was started with. What it cannot do it says with an [IllegalStateException]. */
internal interface PictureDecoder : PacketsIn {
    val name: String

    /** True once the last picture has been given. */
    val isDone: Boolean

    /** The picture that is ready, if there is one. */
    fun next(): DecodedPicture?
    fun close()
}

internal class AndroidPictureDecoder(private val codec: MediaCodec, private val source: MediaFormat) :
    PictureDecoder,
    PacketsIn by PacketsForAndroid(codec) {
    private val info = MediaCodec.BufferInfo()
    private var light = PictureLight.of(source, source)

    override val name: String = codec.name
    override var isDone = false
        private set

    override fun next(): DecodedPicture? {
        val out = codec.dequeueOutputBuffer(info, 0)
        if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            light = PictureLight.of(codec.outputFormat, source)
            return next()
        }
        if (out < 0) return null
        isDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
        if (isDone && info.size == 0) {
            codec.releaseOutputBuffer(out, false)
            return null
        }
        return DecodedPicture(info.presentationTimeUs, light) { codec.releaseOutputBuffer(out, it) }
    }

    override fun close() = codec.letGo()
}

/** The FFmpeg that is in the app for playing. It works on the processor alone, so it is slower and warmer. */
@OptIn(markerClass = [UnstableApi::class])
internal class BundledPictureDecoder private constructor(
    private val decoder: BundledFilmDecoder,
    private val light: PictureLight,
    private val paintsOn: Surface,
) : PictureDecoder,
    PacketsIn by PacketsForFfmpeg(decoder::room, decoder::queue) {

    override val name = BUNDLED_FFMPEG
    override var isDone = false
        private set

    override fun next(): DecodedPicture? {
        val out = askFfmpeg { decoder.decoded() } ?: return null
        if (out.isEndOfStream) {
            isDone = true
            out.release()
            return null
        }
        return DecodedPicture(out.timeUs, light) { isShown ->
            try {
                if (isShown) askFfmpeg { decoder.paint(out, paintsOn) }
            } finally {
                out.release()
            }
        }
    }

    override fun close() = decoder.release()

    companion object {
        private const val PARAMETERS_OF_H264 = 2

        fun of(source: MediaFormat, paintsOn: Surface, largestPacket: Int) = BundledPictureDecoder(
            askFfmpeg { BundledFilmDecoder(formatOf(source), largestPacket) },
            PictureLight.of(source, source),
            paintsOn,
        )

        /** The library takes both parameters of H.264 or none. Without them they have to come with the picture. */
        private fun formatOf(source: MediaFormat): Format {
            val format = MediaFormatUtil.createFormatFromMediaFormat(source)
            val isShort = format.sampleMimeType == MimeTypes.VIDEO_H264 &&
                format.initializationData.size < PARAMETERS_OF_H264
            return if (isShort) format.buildUpon().setInitializationData(emptyList()).build() else format
        }
    }
}
