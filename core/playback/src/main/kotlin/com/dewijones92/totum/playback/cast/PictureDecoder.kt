package com.dewijones92.totum.playback.cast

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.BundledFilmDecoder
import java.nio.ByteBuffer

/** [settle] is called once: with true the picture is painted, with false it is thrown away. */
internal class DecodedPicture(val timeUs: Long, val light: PictureLight, val settle: (Boolean) -> Unit)

/** Paints on the surface it was started with. What it cannot do it says with an [IllegalStateException]. */
internal interface PictureDecoder {
    val name: String

    /** True once the last picture has been given. */
    val isDone: Boolean

    /** Where the next packet goes, or null while there is no room for one. */
    fun room(): ByteBuffer?
    fun queue(bytes: Int, timeUs: Long)
    fun end()

    /** The picture that is ready, if there is one. */
    fun next(): DecodedPicture?
    fun close()
}

internal class AndroidPictureDecoder(
    override val name: String,
    private val source: MediaFormat,
    asked: MediaFormat,
    paintsOn: Surface,
) : PictureDecoder {
    private val codec = MediaCodec.createByCodecName(name).also { made ->
        try {
            made.configure(asked, paintsOn, null, 0)
            made.start()
        } catch (e: IllegalArgumentException) {
            made.release()
            throw e
        } catch (e: IllegalStateException) {
            made.release()
            throw e
        }
    }
    private val info = MediaCodec.BufferInfo()
    private var light = PictureLight.of(source, source)
    private var at = -1

    override var isDone = false
        private set

    override fun room(): ByteBuffer? {
        if (at < 0) at = codec.dequeueInputBuffer(0)
        return if (at < 0) null else codec.getInputBuffer(at)
    }

    override fun queue(bytes: Int, timeUs: Long) = give(bytes, timeUs, flags = 0)

    override fun end() = give(0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)

    private fun give(bytes: Int, timeUs: Long, flags: Int) {
        codec.queueInputBuffer(at, 0, bytes, timeUs, flags)
        at = -1
    }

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

    override fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
    }
}

/** The FFmpeg that is in the app for playing. It works on the processor alone, so it is slower and warmer. */
@OptIn(markerClass = [UnstableApi::class])
internal class BundledPictureDecoder(source: MediaFormat, private val paintsOn: Surface, largestPacket: Int) :
    PictureDecoder {
    private val decoder = asked {
        BundledFilmDecoder(formatOf(source), largestPacket)
    }
    private val light = PictureLight.of(source, source)
    private var packet: DecoderInputBuffer? = null

    override val name = NAME
    override var isDone = false
        private set

    override fun room(): ByteBuffer? {
        val free = packet ?: asked { decoder.room() }?.also { packet = it }
        return free?.data?.apply { clear() }
    }

    override fun queue(bytes: Int, timeUs: Long) = give { free ->
        free.timeUs = timeUs
        checkNotNull(free.data).position(0).limit(bytes)
    }

    override fun end() = give { free -> free.addFlag(C.BUFFER_FLAG_END_OF_STREAM) }

    private fun give(filled: (DecoderInputBuffer) -> Unit) {
        val free = checkNotNull(packet) { "there was no room for this packet" }
        filled(free)
        packet = null
        asked { decoder.queue(free) }
    }

    override fun next(): DecodedPicture? {
        val out = asked { decoder.decoded() } ?: return null
        if (out.isEndOfStream) {
            isDone = true
            out.release()
            return null
        }
        return DecodedPicture(out.timeUs, light) { isShown ->
            try {
                if (isShown) asked { decoder.paint(out, paintsOn) }
            } finally {
                out.release()
            }
        }
    }

    override fun close() = decoder.release()

    private inline fun <T> asked(what: () -> T): T = try {
        what()
    } catch (e: DecoderException) {
        throw IllegalStateException("the bundled picture decoder failed: ${e.message}", e)
    }

    companion object {
        const val NAME = "the bundled ffmpeg"
        private const val PARAMETERS_OF_H264 = 2

        /** The library takes both parameters of H.264 or none. Without them they have to come with the picture. */
        private fun formatOf(source: MediaFormat): Format {
            val format = MediaFormatUtil.createFormatFromMediaFormat(source)
            val isShort = format.sampleMimeType == MimeTypes.VIDEO_H264 &&
                format.initializationData.size < PARAMETERS_OF_H264
            return if (isShort) format.buildUpon().setInitializationData(emptyList()).build() else format
        }
    }
}
