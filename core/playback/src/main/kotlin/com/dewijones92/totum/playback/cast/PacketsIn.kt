package com.dewijones92.totum.playback.cast

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import java.nio.ByteBuffer

/** How packets go into a decoder, which is the same for sound and picture. */
internal interface PacketsIn {
    /** Where the next packet goes, or null while there is no room for one. */
    fun room(): ByteBuffer?
    fun queue(bytes: Int, timeUs: Long)
    fun end()
}

internal class PacketsForAndroid(private val codec: MediaCodec) : PacketsIn {
    private var at = -1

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
}

@OptIn(markerClass = [UnstableApi::class])
internal class PacketsForFfmpeg(
    private val free: () -> DecoderInputBuffer?,
    private val give: (DecoderInputBuffer) -> Unit,
) : PacketsIn {
    private var packet: DecoderInputBuffer? = null

    override fun room(): ByteBuffer? {
        val next = packet ?: askFfmpeg(free)?.also { packet = it }
        return next?.data?.apply { clear() }
    }

    override fun queue(bytes: Int, timeUs: Long) = giveOne { next ->
        next.timeUs = timeUs
        checkNotNull(next.data).position(0).limit(bytes)
    }

    override fun end() = giveOne { next -> next.addFlag(C.BUFFER_FLAG_END_OF_STREAM) }

    private fun giveOne(filled: (DecoderInputBuffer) -> Unit) {
        val next = checkNotNull(packet) { "there was no room for this packet" }
        filled(next)
        packet = null
        askFfmpeg { give(next) }
    }
}

/** The FFmpeg that is in the app for playing. */
internal const val BUNDLED_FFMPEG = "the bundled ffmpeg"

/** What it cannot do it says as Android's decoders do, with an [IllegalStateException]. */
@OptIn(markerClass = [UnstableApi::class])
internal fun <T> askFfmpeg(what: () -> T): T = try {
    what()
} catch (e: DecoderException) {
    throw IllegalStateException("$BUNDLED_FFMPEG failed: ${e.message}", e)
}

/** Lets the decoder go when it does not take the format, and throws what it said. */
internal fun MediaCodec.startedWith(format: MediaFormat, paintsOn: Surface? = null): MediaCodec =
    orUndo({ release() }) {
        configure(format, paintsOn, null, 0)
        start()
        this
    }

/** The same for an encoder. It encodes what is painted on the surface it gives. */
internal fun MediaCodec.startedToEncode(format: MediaFormat): Surface = orUndo({ release() }) {
    configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    createInputSurface().also { paper -> orUndo(paper::release) { start() } }
}

internal fun MediaCodec.letGo() {
    runCatching { stop() }
    runCatching { release() }
}
