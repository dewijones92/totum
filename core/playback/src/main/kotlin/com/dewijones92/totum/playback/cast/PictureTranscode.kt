package com.dewijones92.totum.playback.cast

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MediaExtractorCompat
import com.dewijones92.totum.common.Diag

/** One run of the converter: from [ConvertPlan.startUs] on, picture by picture, all on the thread that calls [run]. */
@OptIn(markerClass = [UnstableApi::class])
internal class PictureTranscode(
    private val plan: ConvertPlan,
    private val extractor: MediaExtractorCompat,
    private val track: Int,
    private val sink: ConvertSink,
    private val mayBreakOff: Boolean,
) {
    private val source = extractor.getTrackFormat(track)
    private val info = MediaCodec.BufferInfo()
    private val schedule = FrameSchedule(plan.startUs, plan.endUs, plan.shape.mostFps)
    private val encoder = PictureEncoder(plan.shape, sink)
    private val canvas = orUndo(encoder::close) {
        PictureCanvas(encoder.input, plan.shape.width, plan.shape.height)
    }
    private val decoder = orUndo({
        canvas.close()
        encoder.close()
    }) { PictureDecoders.of(source, canvas.input, plan.label) }
    private var lastFedUs = plan.startUs
    private var sourceDone = false
    private var decodedDone = false

    fun run() {
        extractor.selectTrack(track)
        extractor.seekTo(plan.startUs, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
        Diag.log(
            "cast",
            "dewidebug picture ${plan.label} from ${plan.startUs / MILLI}ms: decoded by ${decoder.name} from the key " +
                "frame at ${extractor.sampleTime / MILLI}ms, encoded by ${encoder.name} as ${plan.shape}",
        )
        while (!encoder.isDone && !sink.stale()) {
            sink.waitWhileAhead()
            val work = feed() + decoded() + encoder.drain()
            if (work == 0) Thread.sleep(IDLE_MS)
        }
    }

    private fun feed(): Int {
        if (sourceDone) return 0
        val at = decoder.dequeueInputBuffer(0)
        if (at < 0) return 0
        val bytes = extractor.readSampleData(checkNotNull(decoder.getInputBuffer(at)), 0)
        if (bytes < 0) {
            if (mayBreakOff && EarlyEnds.isTooSoon(lastFedUs, plan.endUs, plan.trustedEndUs)) {
                throw EarlyEnd(lastFedUs, "the picture ended at ${lastFedUs / MILLI}ms of ${plan.endUs / MILLI}ms")
            }
            sourceDone = true
            decoder.queueInputBuffer(at, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        } else {
            lastFedUs = extractor.sampleTime
            decoder.queueInputBuffer(at, 0, bytes, lastFedUs, 0)
            extractor.advance()
        }
        return 1
    }

    private fun decoded(): Int {
        if (decodedDone) return 0
        val at = decoder.dequeueOutputBuffer(info, 0)
        when {
            at == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> lightIs(PictureLight.of(decoder.outputFormat, source))
            at < 0 -> return 0
            info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0 -> show(at, info.presentationTimeUs)
            else -> {
                if (info.size > 0) show(at, info.presentationTimeUs) else decoder.releaseOutputBuffer(at, false)
                finish()
            }
        }
        return 1
    }

    private fun lightIs(light: PictureLight) {
        canvas.lightIs(light)
        if (light != PictureLight.SDR) {
            Diag.log("cast", "dewidebug picture ${plan.label}: the decoder leaves it as $light, so it is made SDR here")
        }
    }

    private fun show(buffer: Int, atUs: Long) {
        if (atUs < plan.startUs) return decoder.releaseOutputBuffer(buffer, false)
        val isFirst = schedule.nothingYet
        val holes = schedule.holesBefore(atUs)
        if (!isFirst) holes.forEach(::sendOut)
        val goesOut = schedule.takes(atUs)
        val isNeeded = goesOut || isFirst && holes.isNotEmpty()
        decoder.releaseOutputBuffer(buffer, isNeeded)
        if (isNeeded) canvas.takeIn()
        if (isFirst) holes.forEach(::sendOut)
        if (goesOut) sendOut(atUs)
    }

    /** The last picture stays up until the sound ends. */
    private fun finish() {
        decodedDone = true
        val isBlack = schedule.nothingYet
        schedule.rest().forEach { paint(it, isBlack) }
        encoder.end()
    }

    private fun sendOut(atUs: Long) = paint(atUs, black = false)

    private fun paint(atUs: Long, black: Boolean) {
        if (sink.stale()) return
        encoder.before(atUs)
        canvas.sendOut(atUs, black)
        encoder.given()
    }

    fun close() {
        runCatching { decoder.stop() }
        runCatching { decoder.release() }
        runCatching { canvas.close() }
        encoder.close()
        extractor.release()
    }

    private companion object {
        const val MILLI = 1_000L
        const val IDLE_MS = 2L
    }
}

/** A phone has few codecs, so none may stay behind when the next one fails. */
private inline fun <T> orUndo(undo: () -> Unit, make: () -> T): T = try {
    make()
} catch (e: IllegalStateException) {
    undo()
    throw e
}

/** H.264 from what is painted on [input]. It hands every picture on to [sink]. */
private class PictureEncoder(private val shape: ConvertedShape, private val sink: ConvertSink) {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also { made ->
        try {
            made.configure(format(), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        } catch (e: IllegalStateException) {
            made.release()
            throw e
        }
    }
    private val info = MediaCodec.BufferInfo()
    private var inside = 0
    private var askedForKeyAt = Long.MIN_VALUE
    private var sinceAsked = 0

    val input = codec.createInputSurface().also { codec.start() }
    val name: String get() = codec.name
    var isDone = false
        private set

    private fun format() = MediaFormat().apply {
        setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_VIDEO_AVC)
        setInteger(MediaFormat.KEY_WIDTH, shape.width)
        setInteger(MediaFormat.KEY_HEIGHT, shape.height)
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, shape.kbps * BITS_PER_KBIT)
        setInteger(MediaFormat.KEY_FRAME_RATE, USUAL_FPS)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, PIECE_S)
        setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        setInteger(MediaFormat.KEY_PRIORITY, AS_FAST_AS_IT_GOES)
        setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
        setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
    }

    /** A piece begins with a key frame. Everything before it has to be out first, or an earlier one becomes it. */
    fun before(atUs: Long) {
        drain()
        val due = sink.nextKeyUs
        if (atUs < due) return
        if (askedForKeyAt == due && sinceAsked < ASK_AGAIN_AFTER) return
        val began = System.nanoTime()
        while (inside > 0 && System.nanoTime() - began < EMPTY_NS) if (drain() == 0) Thread.sleep(1)
        codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        askedForKeyAt = due
        sinceAsked = 0
    }

    fun given() {
        inside++
        sinceAsked++
    }

    fun end() = codec.signalEndOfInputStream()

    fun drain(): Int {
        var drained = 0
        while (!isDone) {
            val at = codec.dequeueOutputBuffer(info, 0)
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
        runCatching { codec.stop() }
        runCatching { codec.release() }
        input.release()
    }

    private companion object {
        const val BITS_PER_KBIT = 1_000
        const val USUAL_FPS = 30
        const val PIECE_S = 4
        const val AS_FAST_AS_IT_GOES = 1
        const val ASK_AGAIN_AFTER = 10
        const val EMPTY_NS = 60_000_000L
    }
}
