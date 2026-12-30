package com.dewijones92.totum.playback

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.karaoke.DecodedSound
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decodes one short sound file whole, or null when this device cannot. */
public suspend fun decodedPiece(file: ByteArray): DecodedSound? = try {
    val asked = currentCoroutineContext()
    decode(file) { asked.ensureActive() }
} catch (e: CancellationException) {
    throw e
} catch (e: IOException) {
    refused(e)
} catch (e: IllegalStateException) {
    refused(e)
} catch (e: IllegalArgumentException) {
    refused(e)
}

private fun refused(e: Exception): DecodedSound? {
    Diag.warn("karaoke", "dewidebug a piece of a song could not be decoded", e)
    return null
}

private fun decode(file: ByteArray, stillWanted: () -> Unit): DecodedSound? {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(InMemory(file))
        val track = (0 until extractor.trackCount)
            .firstOrNull { extractor.getTrackFormat(it).mime.startsWith("audio/") } ?: return null
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        codec = MediaCodec.createDecoderByType(format.mime)
        codec.configure(format, null, null, 0)
        codec.start()
        return codec.runThrough(extractor, stillWanted)
    } finally {
        codec?.release()
        extractor.release()
    }
}

private val MediaFormat.mime: String get() = getString(MediaFormat.KEY_MIME).orEmpty()

private fun MediaCodec.runThrough(extractor: MediaExtractor, stillWanted: () -> Unit): DecodedSound? {
    val info = MediaCodec.BufferInfo()
    val sound = Collected()
    var fed = Fed.NOTHING
    val finished = untilFinished(stillWanted) {
        if (fed != Fed.ALL) fed = feed(extractor)
        val at = dequeueOutputBuffer(info, WAIT_US)
        if (at >= 0) {
            if (info.size > 0) sound.add(checkNotNull(getOutputBuffer(at)), info)
            releaseOutputBuffer(at, false)
        }
        when {
            at >= 0 && info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 -> Turn.FINISHED
            at >= 0 || fed == Fed.SOME -> Turn.MOVED
            else -> Turn.NOTHING
        }
    }
    if (!finished) {
        Diag.warn("karaoke", "dewidebug the decoder of a piece stood still for $STANDS_STILL_MS ms and is given up")
        return null
    }
    val made = outputFormat
    val plain = !made.containsKey(MediaFormat.KEY_PCM_ENCODING) ||
        made.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_16BIT
    if (!plain) return null
    return DecodedSound(
        sound.samples(),
        channels = made.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
        sampleRate = made.getInteger(MediaFormat.KEY_SAMPLE_RATE),
    )
}

private enum class Fed { NOTHING, SOME, ALL }

private fun MediaCodec.feed(extractor: MediaExtractor): Fed {
    val at = dequeueInputBuffer(WAIT_US)
    if (at < 0) return Fed.NOTHING
    val size = extractor.readSampleData(checkNotNull(getInputBuffer(at)), 0)
    val over = size < 0
    val flags = if (over) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
    queueInputBuffer(at, 0, maxOf(size, 0), if (over) 0 else extractor.sampleTime, flags)
    extractor.advance()
    return if (over) Fed.ALL else Fed.SOME
}

private class Collected {
    private var all = ShortArray(FIRST_SIZE)
    private var size = 0

    fun add(buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        buffer.position(info.offset).limit(info.offset + info.size)
        val new = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
        val count = new.remaining()
        if (size + count > all.size) all = all.copyOf(maxOf(all.size * 2, size + count))
        new.get(all, size, count)
        size += count
    }

    fun samples(): ShortArray = all.copyOf(size)
}

private class InMemory(private val bytes: ByteArray) : MediaDataSource() {
    override fun getSize(): Long = bytes.size.toLong()

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        val count = minOf(size.toLong(), bytes.size - position).toInt()
        if (count <= 0) return if (size == 0) 0 else -1
        bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        return count
    }

    override fun close() = Unit
}

private const val WAIT_US = 5_000L
private const val FIRST_SIZE = 1 shl 20
