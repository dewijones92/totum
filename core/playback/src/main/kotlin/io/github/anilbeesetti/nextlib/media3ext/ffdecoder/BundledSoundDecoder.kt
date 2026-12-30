package io.github.anilbeesetti.nextlib.media3ext.ffdecoder

import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import com.dewijones92.totum.playback.cast.DecodersGoing

/** The library keeps its decoder to its own package, so the door to it stands here. It gives 16-bit sound. */
@UnstableApi
internal class BundledSoundDecoder(format: Format) {

    private val decoder = DecodersGoing.ofTheApp.whenFewAreGoing {
        FfmpegAudioDecoder(format, BUFFERS, BUFFERS, LARGEST_PACKET, false)
    }

    val sampleRate: Int get() = decoder.sampleRate
    val channels: Int get() = decoder.channelCount

    fun room(): DecoderInputBuffer? = decoder.dequeueInputBuffer()

    fun queue(packet: DecoderInputBuffer) = decoder.queueInputBuffer(packet)

    fun decoded(): SimpleDecoderOutputBuffer? = decoder.dequeueOutputBuffer()

    fun release() = DecodersGoing.ofTheApp.letGo(decoder.name, decoder::release)

    private companion object {
        const val BUFFERS = 8
        const val LARGEST_PACKET = 512 * 1024
    }
}
