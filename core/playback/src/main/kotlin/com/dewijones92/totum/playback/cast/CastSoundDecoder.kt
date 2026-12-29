package com.dewijones92.totum.playback.cast

import android.media.MediaCodec
import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.FFMPEG_PREFERRED_AUDIO_MIME_TYPES
import com.dewijones92.totum.playback.safeFfmpegSupports
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.BundledSoundDecoder
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 16-bit sound, only good until the next piece is asked for. */
internal class DecodedSound(val pcm: ByteBuffer, val timeUs: Long, val sampleRate: Int, val channels: Int)

internal interface CastSoundDecoder {
    val name: String

    /** True once the last piece has been given. */
    val isDone: Boolean

    /** Where the next packet goes, or null while there is no room for one. */
    fun room(): ByteBuffer?
    fun queue(bytes: Int, timeUs: Long)
    fun end()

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
            BundledDecoder(format)
        } else {
            try {
                PlatformDecoder(format, mime)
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
        if (bundled) BundledDecoder(format) else throw noDecoder
}

private class PlatformDecoder(format: MediaFormat, mime: String) : CastSoundDecoder {
    private val codec = MediaCodec.createDecoderByType(mime).also { made ->
        try {
            made.configure(format, null, null, 0)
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
    private var at = -1

    override val name: String get() = codec.name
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

    override fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
    }

    private companion object {
        const val PCM = MediaFormat.KEY_PCM_ENCODING
    }
}

@OptIn(markerClass = [UnstableApi::class])
private class BundledDecoder(format: MediaFormat) : CastSoundDecoder {
    private val decoder = asked { BundledSoundDecoder(MediaFormatUtil.createFormatFromMediaFormat(format)) }
    private var packet: DecoderInputBuffer? = null

    override val name = "the bundled ffmpeg"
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

    override fun drain(each: (DecodedSound) -> Unit): Int {
        var drained = 0
        while (!isDone) {
            val out = asked { decoder.decoded() } ?: break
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

    private inline fun <T> asked(what: () -> T): T = try {
        what()
    } catch (e: DecoderException) {
        throw IllegalStateException("the bundled sound decoder failed: ${e.message}", e)
    }
}
