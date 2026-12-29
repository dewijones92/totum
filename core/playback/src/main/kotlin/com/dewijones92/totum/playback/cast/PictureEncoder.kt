package com.dewijones92.totum.playback.cast

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle

/** A phone has few codecs, so none may stay behind when the next one fails. */
internal inline fun <T> orUndo(undo: () -> Unit, make: () -> T): T {
    var isMade = false
    try {
        return make().also { isMade = true }
    } finally {
        if (!isMade) undo()
    }
}

/** H.264 from what is painted on [input]. It hands every picture on to [sink]. */
internal class PictureEncoder(
    private val shape: ConvertedShape,
    private val sink: ConvertSink,
    private val fps: Int = USUAL_FPS,
) {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private val info = MediaCodec.BufferInfo()
    private var inside = 0
    private var askedForPiece = Long.MIN_VALUE
    private var sinceAsked = 0

    /** Whether the sink has a picture already. */
    var gaveAny = false
        private set

    val input = asItTakesTheShape { codec.startedToEncode(format()) }
    val name: String get() = codec.name
    var isDone = false
        private set

    private inline fun <T> asItTakesTheShape(what: () -> T): T = try {
        what()
    } catch (e: IllegalArgumentException) {
        throw ShapeRefused(shape, e)
    } catch (e: IllegalStateException) {
        throw if (gaveAny) e else ShapeRefused(shape, e)
    }

    private fun format() = MediaFormat().apply {
        setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_VIDEO_AVC)
        setInteger(MediaFormat.KEY_WIDTH, shape.width)
        setInteger(MediaFormat.KEY_HEIGHT, shape.height)
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, shape.kbps * BITS_PER_KBIT)
        setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, PIECE_S)
        setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        setInteger(MediaFormat.KEY_PRIORITY, AS_FAST_AS_IT_GOES)
        setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
        setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
    }

    /**
     * A piece begins with a key frame. Which piece that is depends on what goes in: where a picture stands still, a
     * whole piece can go in before the encoder has given anything, and [ConvertSink.nextKeyUs] knows what came out.
     */
    fun before(atUs: Long) {
        drain()
        val piece = atUs / PIECE_US
        if (atUs < sink.nextKeyUs || (piece <= askedForPiece && sinceAsked < ASK_AGAIN_AFTER)) return
        letAllOut()
        codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        askedForPiece = piece
        sinceAsked = 0
    }

    /** Or an earlier picture becomes the key frame. One that keeps a picture back is not waited for. */
    private fun letAllOut() {
        var cameOutAt = System.nanoTime()
        while (inside > 0 && System.nanoTime() - cameOutAt < EMPTY_NS) {
            if (drain() == 0) Thread.sleep(1) else cameOutAt = System.nanoTime()
        }
    }

    fun given() {
        inside++
        sinceAsked++
    }

    fun end() = codec.signalEndOfInputStream()

    fun drain(): Int {
        var drained = 0
        while (!isDone) {
            val at = asItTakesTheShape { codec.dequeueOutputBuffer(info, 0) }
            when {
                at >= 0 -> cameOut(at)
                at == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> sink.parameters(parametersIn(codec.outputFormat))
                else -> return drained
            }
            drained++
        }
        return drained
    }

    private fun cameOut(at: Int) {
        val isPicture = info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
        if (isPicture) {
            inside--
            val buffer = checkNotNull(codec.getOutputBuffer(at))
            buffer.position(info.offset)
            val bytes = ByteArray(info.size).also(buffer::get)
            gaveAny = true
            sink.picture(info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0, bytes)
        }
        codec.releaseOutputBuffer(at, false)
        isDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
    }

    private fun parametersIn(format: MediaFormat): ByteArray = listOf("csd-0", "csd-1")
        .mapNotNull(format::getByteBuffer)
        .map { buffer -> ByteArray(buffer.remaining()).also { buffer.duplicate().get(it) } }
        .fold(ByteArray(0), ByteArray::plus)

    fun close() {
        codec.letGo()
        input.release()
    }

    private companion object {
        const val BITS_PER_KBIT = 1_000
        const val USUAL_FPS = 30
        const val PIECE_S = 4
        const val PIECE_US = PIECE_S * 1_000_000L
        const val AS_FAST_AS_IT_GOES = 1
        const val ASK_AGAIN_AFTER = 10
        const val EMPTY_NS = 60_000_000L
    }
}
