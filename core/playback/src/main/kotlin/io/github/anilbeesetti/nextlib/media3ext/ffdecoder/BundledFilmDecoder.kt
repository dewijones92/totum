package io.github.anilbeesetti.nextlib.media3ext.ffdecoder

import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.VideoDecoderOutputBuffer
import com.dewijones92.totum.playback.cast.DecodersGoing

/** The door to the library's picture decoder, as [BundledSoundDecoder] is to its sound. It paints 8 bits. */
@UnstableApi
internal class BundledFilmDecoder(format: Format, largestPacket: Int) {

    private val decoder = DecodersGoing.ofTheApp.whenFewAreGoing {
        FfmpegVideoDecoder(BUFFERS, BUFFERS, largestPacket, threads(), format)
    }.apply { setOutputMode(C.VIDEO_OUTPUT_MODE_SURFACE_YUV) }

    val name: String get() = decoder.name

    fun room(): DecoderInputBuffer? = decoder.dequeueInputBuffer()

    fun queue(packet: DecoderInputBuffer) = decoder.queueInputBuffer(packet)

    fun decoded(): VideoDecoderOutputBuffer? = decoder.dequeueOutputBuffer()

    fun paint(picture: VideoDecoderOutputBuffer, on: Surface) = decoder.renderToSurface(picture, on)

    fun release() = DecodersGoing.ofTheApp.letGo(decoder.name, decoder::release)

    private companion object {
        const val BUFFERS = 4
        const val MOST_THREADS = 8

        fun threads() = Runtime.getRuntime().availableProcessors().coerceIn(1, MOST_THREADS)
    }
}
