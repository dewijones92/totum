package com.dewijones92.totum.playback.cast

import android.media.MediaCodec
import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.FFMPEG_PREFERRED_AUDIO_MIME_TYPES
import com.dewijones92.totum.playback.safeFfmpegSupports
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.BundledSoundDecoder
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 16-bit sound, only good until the next piece is asked for. */
internal class DecodedSound(val pcm: ByteBuffer, val timeUs: Long, val sampleRate: Int, val channels: Int)

internal interface CastSoundDecoder : PacketsIn {
    val name: String

    /** True once the last piece has been given. */
    val isDone: Boolean

    /** Gives each piece that is ready, and says how much was done. */
    fun drain(each: (DecodedSound) -> Unit): Int
    fun close()
}

@OptIn(markerClass = [UnstableApi::class])
internal object CastSoundDecoders {

    /** The same choice as the player makes: Dolby and DTS go to the bundled decoder, the rest to the phone's own. */
    fun of(format: MediaFormat, label: String): CastSoundDecoder {
        val mime = checkNotNull(format.getString(MediaFormat.KEY_MIME)) { "a sound without a kind in $label" }
        val bundled = safeFfmpegSupports(mime)
        val decoder = if (bundled && mime in FFMPEG_PREFERRED_AUDIO_MIME_TYPES) {
            ffmpegFor(format)
        } else {
            try {
                PlatformDecoder(MediaCodec.createDecoderByType(mime).startedWith(format))
            } catch (e: IOException) {
                insteadOf(e, format, bundled)
            } catch (e: IllegalArgumentException) {
                insteadOf(e, format, bundled)
            }
        }
        Diag.log("cast", "dewidebug audio $label: $mime is decoded by ${decoder.name} [bundled one takes it=$bundled]")
        return decoder
    }

    private fun insteadOf(noDecoder: Exception, format: MediaFormat, bundled: Boolean): CastSoundDecoder =
        if (bundled) ffmpegFor(format) else throw noDecoder

    private fun ffmpegFor(format: MediaFormat): CastSoundDecoder =
        BundledDecoder(askFfmpeg { BundledSoundDecoder(MediaFormatUtil.createFormatFromMediaFormat(format)) })
}

private class PlatformDecoder(private val codec: MediaCodec) :
    CastSoundDecoder,
    PacketsIn by PacketsForAndroid(codec) {
    private val info = MediaCodec.BufferInfo()

    override val name: String get() = codec.name
    override var isDone = false
        private set

    override fun drain(each: (DecodedSound) -> Unit): Int {
        var drained = 0
        while (!isDone) {
            val o = codec.dequeueOutputBuffer(info, 0)
            if (o >= 0) {
                drained++
                if (info.size > 0) each(sound(codec.getOutputBuffer(o)!!))
                codec.releaseOutputBuffer(o, false)
                isDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            } else if (o != MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                break
            }
        }
        return drained
    }

    private fun sound(out: ByteBuffer): DecodedSound {
        out.position(info.offset).limit(info.offset + info.size)
        val format = codec.outputFormat
        val kind = kindOf(if (format.containsKey(PCM)) format.getInteger(PCM) else C.ENCODING_PCM_16BIT)
        return DecodedSound(
            PcmTo16Bit.of(out.slice().order(ByteOrder.nativeOrder()), kind),
            info.presentationTimeUs,
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
        )
    }

    private fun kindOf(encoding: Int): PcmKind = when (encoding) {
        C.ENCODING_PCM_8BIT -> PcmKind.BITS_8
        C.ENCODING_PCM_24BIT -> PcmKind.BITS_24
        C.ENCODING_PCM_32BIT -> PcmKind.BITS_32
        C.ENCODING_PCM_FLOAT -> PcmKind.FLOAT
        else -> PcmKind.BITS_16
    }

    override fun close() = codec.letGo()

    private companion object {
        const val PCM = MediaFormat.KEY_PCM_ENCODING
    }
}

@OptIn(markerClass = [UnstableApi::class])
private class BundledDecoder(private val decoder: BundledSoundDecoder) :
    CastSoundDecoder,
    PacketsIn by PacketsForFfmpeg(decoder::room, decoder::queue) {

    override val name = BUNDLED_FFMPEG
    override var isDone = false
        private set

    override fun drain(each: (DecodedSound) -> Unit): Int {
        var drained = 0
        while (!isDone) {
            val out = askFfmpeg { decoder.decoded() } ?: break
            drained++
            isDone = out.isEndOfStream
            val pcm = out.data
            if (!isDone && pcm != null && pcm.hasRemaining()) {
                val native = pcm.slice().order(ByteOrder.nativeOrder())
                each(DecodedSound(native, out.timeUs, decoder.sampleRate, decoder.channels))
            }
            out.release()
        }
        return drained
    }

    override fun close() = decoder.release()
}
