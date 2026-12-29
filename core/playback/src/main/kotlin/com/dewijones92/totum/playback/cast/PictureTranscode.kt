package com.dewijones92.totum.playback.cast

import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MediaExtractorCompat
import com.dewijones92.totum.common.Diag
import kotlin.system.measureNanoTime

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
    private val isMpeg2 = source.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_MPEG2
    private val order = PictureOrder(isCountedOn = isMpeg2)
    private val schedule = FrameSchedule(plan.startUs, plan.endUs, plan.shape.mostFps)
    private val encoder = PictureEncoder(plan.shape, sink)
    private val canvas = orUndo(encoder::close) {
        PictureCanvas(encoder.input, plan.shape.width, plan.shape.height)
    }
    private val decoder = orUndo({
        canvas.close()
        encoder.close()
    }) { decoders.started(source, canvas.input, plan.label) }
    private var light: PictureLight? = null
    private var inHalves = false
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
        var movedAt = System.nanoTime()
        while (!encoder.isDone && !sink.stale()) {
            movedAt += waited()
            val work = feed() + decoded() + encoder.drain()
            if (work > 0) {
                movedAt = System.nanoTime()
            } else {
                if (System.nanoTime() - movedAt > LONGEST_STILL_NS) throw DecoderBroke(decoder.name, standsStill())
                Thread.sleep(IDLE_MS)
            }
        }
    }

    private fun waited(): Long = measureNanoTime(sink::waitWhileAhead)

    private fun standsStill() = IllegalStateException(
        "nothing moved in ${LONGEST_STILL_NS / NANOS_PER_S}s; read to ${lastFedUs / MILLI}ms, " +
            "all read=$sourceDone, all decoded=$decodedDone",
    )

    private fun feed(): Int {
        if (sourceDone) return 0
        val room = asked { room() } ?: return 0
        val bytes = extractor.readSampleData(room, 0)
        if (bytes < 0) {
            if (mayBreakOff && EarlyEnds.isTooSoon(lastFedUs, plan.endUs, plan.trustedEndUs)) {
                throw EarlyEnd(lastFedUs, "the picture ended at ${lastFedUs / MILLI}ms of ${plan.endUs / MILLI}ms")
            }
            sourceDone = true
            asked { end() }
        } else {
            lastFedUs = extractor.sampleTime
            if (!inHalves && isMpeg2 && Mpeg2Fields.areIn(room, bytes)) takeOneHalf()
            val isLonger = isMpeg2 && Mpeg2Fields.areThreeIn(room, bytes)
            asked { queue(bytes, order.marked(lastFedUs, isLonger)) }
            extractor.advance()
        }
        return 1
    }

    /** Half the lines are lost and nothing has the edge of a comb. */
    private fun takeOneHalf() {
        inHalves = true
        canvas.oneHalfOf(source.getInteger(MediaFormat.KEY_HEIGHT))
        Diag.log("cast", "dewidebug picture ${plan.label}: taken in halves, so every other line is left out")
    }

    private fun decoded(): Int {
        if (decodedDone) return 0
        val picture = asked { next() }
        if (picture != null) show(picture)
        if (decoder.isDone) finish()
        return if (picture != null || decodedDone) 1 else 0
    }

    private inline fun <T> asked(what: PictureDecoder.() -> T): T = try {
        decoder.what()
    } catch (e: IllegalStateException) {
        throw DecoderBroke(decoder.name, e)
    }

    private fun lightIs(new: PictureLight) {
        light = new
        canvas.lightIs(new)
        if (new != PictureLight.SDR) {
            Diag.log("cast", "dewidebug picture ${plan.label}: the decoder leaves it as $new, so it is made SDR here")
        }
    }

    private fun show(picture: DecodedPicture) {
        val atUs = order.placeOf(picture.timeUs)
        if (atUs < plan.startUs || atUs >= plan.endUs) asked { picture.settle(false) }
        if (atUs >= plan.endUs) return finish()
        if (atUs < plan.startUs) return
        if (picture.light != light) lightIs(picture.light)
        val isFirst = schedule.nothingYet
        val holes = schedule.holesBefore(atUs)
        if (!isFirst) holes.forEach(::sendOut)
        val goesOut = schedule.takes(atUs)
        val isNeeded = goesOut || isFirst && holes.isNotEmpty()
        asked {
            picture.settle(isNeeded)
            if (isNeeded) canvas.takeIn()
        }
        if (isFirst) holes.forEach(::sendOut)
        if (goesOut) sendOut(atUs)
    }

    /** The last picture stays up until the sound ends. A film that goes on after its sound is not read any further. */
    private fun finish() {
        if (decodedDone) return
        decodedDone = true
        sourceDone = true
        val isBlack = schedule.nothingYet
        schedule.rest().forEach { paint(it, isBlack) }
        encoder.end()
    }

    private fun sendOut(atUs: Long) = paint(atUs, black = false)

    /** It waits here too, because one picture can stand for an hour. */
    private fun paint(atUs: Long, black: Boolean) {
        waited()
        if (sink.stale()) return
        encoder.before(atUs)
        canvas.sendOut(atUs, black)
        encoder.given()
    }

    fun close() {
        runCatching { decoder.close() }
        runCatching { canvas.close() }
        encoder.close()
        extractor.release()
    }

    private companion object {
        const val MILLI = 1_000L
        const val IDLE_MS = 2L
        const val NANOS_PER_S = 1_000_000_000L
        const val LONGEST_STILL_NS = 10 * NANOS_PER_S
    }
}
