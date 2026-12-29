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

    /** What is up where this run begins. It is shown when nothing newer comes in time, or at all. */
    private var upBefore: DecodedPicture? = null
    private var isBlack = false
    private var inHalves = false
    private var lastFedUs = plan.startUs
    private var sourceDone = false
    private var decodedDone = false

    val keys: KeyFramesInPlace get() = encoder.keys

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
            movedAt += measureNanoTime(sink::waitWhileAhead)
            val work = feed() + decoded() + encoder.drain()
            if (work > 0) {
                movedAt = System.nanoTime()
            } else {
                if (System.nanoTime() - movedAt > LONGEST_STILL_NS) throw DecoderBroke(decoder.name, standsStill())
                Thread.sleep(IDLE_MS)
            }
        }
    }

    private fun standsStill() = IllegalStateException(
        "nothing moved in ${LONGEST_STILL_NS / NANOS_PER_S}s; read to ${lastFedUs / MILLI}ms, " +
            "all read=$sourceDone, all decoded=$decodedDone",
    )

    private fun feed(): Int {
        if (sourceDone) return 0
        val room = asked { room() } ?: return 0
        val bytes: Int
        sink.hasRead(measureNanoTime { bytes = extractor.readSampleData(room, 0) })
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
            sink.hasRead(measureNanoTime { extractor.advance() })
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

    private fun takeIn(picture: DecodedPicture) {
        val new = picture.light
        if (new != light) {
            light = new
            canvas.lightIs(new)
            if (new != PictureLight.SDR) {
                Diag.log("cast", "dewidebug picture ${plan.label}: decoded as $new, so it is made SDR here")
            }
        }
        asked {
            picture.settle(true)
            canvas.takeIn()
        }
    }

    private fun show(picture: DecodedPicture) {
        val atUs = order.placeOf(picture.timeUs)
        when {
            atUs < plan.startUs -> keepAsUpBefore(picture)
            atUs < plan.endUs -> showAt(atUs, picture)
            else -> {
                asked { picture.settle(false) }
                finish()
            }
        }
    }

    private fun showAt(atUs: Long, picture: DecodedPicture) {
        val isFirst = schedule.nothingYet
        val holes = schedule.holesBefore(atUs)
        val fillsTheHoles = isFirst && holes.isNotEmpty() && !takeInUpBefore()
        keepAsUpBefore(null)
        if (!fillsTheHoles) holes.forEach(::paint)
        val goesOut = schedule.takes(atUs)
        if (goesOut || fillsTheHoles) takeIn(picture) else asked { picture.settle(false) }
        if (fillsTheHoles) holes.forEach(::paint)
        if (goesOut) paint(atUs)
    }

    private fun keepAsUpBefore(picture: DecodedPicture?) {
        val older = upBefore ?: return run { upBefore = picture }
        upBefore = picture
        asked { older.settle(false) }
    }

    private fun takeInUpBefore(): Boolean {
        val picture = upBefore ?: return false
        upBefore = null
        takeIn(picture)
        return true
    }

    /** The last picture stays up until the sound ends. A film that goes on after its sound is not read any further. */
    private fun finish() {
        if (decodedDone) return
        decodedDone = true
        sourceDone = true
        val isFirst = schedule.nothingYet
        val rest = schedule.rest()
        isBlack = isFirst && rest.isNotEmpty() && !takeInUpBefore()
        rest.forEach(::paint)
        encoder.end()
    }

    /** It waits here too, because one picture can stand for an hour. */
    private fun paint(atUs: Long) {
        sink.waitWhileAhead()
        if (sink.stale()) return
        encoder.before(atUs)
        canvas.sendOut(atUs, isBlack)
        encoder.given()
    }

    fun close() {
        runCatching { keepAsUpBefore(null) }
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
