package com.dewijones92.totum.playback.cast

import android.media.MediaCodec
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
    decoders: PictureDecoders,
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
    }) { decoders.started(source, canvas.input, plan.label) }
    private var lastFedUs = plan.startUs
    private var sourceDone = false
    private var decodedDone = false

    /** Whether a new run could take the place of this one without the device seeing a picture twice. */
    val gaveNothing: Boolean get() = !encoder.gaveAny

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
        val at = asked { dequeueInputBuffer(0) }
        if (at < 0) return 0
        val room = asked { checkNotNull(getInputBuffer(at)) }
        val bytes = extractor.readSampleData(room, 0)
        if (bytes < 0) {
            if (mayBreakOff && EarlyEnds.isTooSoon(lastFedUs, plan.endUs, plan.trustedEndUs)) {
                throw EarlyEnd(lastFedUs, "the picture ended at ${lastFedUs / MILLI}ms of ${plan.endUs / MILLI}ms")
            }
            sourceDone = true
            asked { queueInputBuffer(at, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
        } else {
            lastFedUs = extractor.sampleTime
            asked { queueInputBuffer(at, 0, bytes, lastFedUs, 0) }
            extractor.advance()
        }
        return 1
    }

    private fun decoded(): Int {
        if (decodedDone) return 0
        val at = asked { dequeueOutputBuffer(info, 0) }
        when {
            at == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> lightIs(asked { PictureLight.of(outputFormat, source) })
            at < 0 -> return 0
            info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0 -> show(at, info.presentationTimeUs)
            else -> {
                if (info.size > 0) show(at, info.presentationTimeUs) else asked { releaseOutputBuffer(at, false) }
                finish()
            }
        }
        return 1
    }

    private inline fun <T> asked(what: MediaCodec.() -> T): T = try {
        decoder.what()
    } catch (e: IllegalStateException) {
        throw DecoderBroke(decoder.name, e)
    }

    private fun lightIs(light: PictureLight) {
        canvas.lightIs(light)
        if (light != PictureLight.SDR) {
            Diag.log("cast", "dewidebug picture ${plan.label}: the decoder leaves it as $light, so it is made SDR here")
        }
    }

    private fun show(buffer: Int, atUs: Long) {
        if (atUs < plan.startUs) return asked { releaseOutputBuffer(buffer, false) }
        val isFirst = schedule.nothingYet
        val holes = schedule.holesBefore(atUs)
        if (!isFirst) holes.forEach(::sendOut)
        val goesOut = schedule.takes(atUs)
        val isNeeded = goesOut || isFirst && holes.isNotEmpty()
        asked {
            releaseOutputBuffer(buffer, isNeeded)
            if (isNeeded) canvas.takeIn()
        }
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
