package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import kotlin.math.roundToInt

internal class ProcessedAudio(
    private val engine: AudioEngine,
    private val label: String,
    cuts: Boolean,
) {
    val timeline = CastTimeline(cuts = cuts) { durationUs }
    private var silence: ByteArray? = null
    private val pieces = PiecesOnDemand("audio", label, Making(), if (cuts) null else engine.keep)

    lateinit var format: AacFormat
        private set
    var durationUs: Long = UNKNOWN_US
        private set
    var framesPerSegment: Int = 0
        private set

    val segmentSamples: Long get() = framesPerSegment.toLong() * Fmp4Aac.SAMPLES_PER_FRAME

    val summary: String get() = engine.summary

    fun prepare() {
        val probed = engine.probe()
        val rate = probed.sampleRate
        val channels = probed.channels.coerceIn(1, 2)
        durationUs = probed.durationUs
        format = AacFormat(rate, channels, aacLcConfig(rate, channels))
        framesPerSegment = (SEGMENT_SECONDS * rate / Fmp4Aac.SAMPLES_PER_FRAME).roundToInt()
        Diag.log(
            "cast",
            "audio $label prepared: ${rate}Hz ${channels}ch " +
                "duration=${durationUs / MILLI}ms segment=${segmentSamples * MILLI / rate}ms",
        )
    }

    fun init(): ByteArray = Fmp4Aac.init(format)

    fun segment(n: Int): ByteArray = pieces.get(n)

    /** What was chosen for the sound has changed. */
    fun renew() = pieces.renew()

    fun close() {
        pieces.close()
        engine.close()
        pieces.release()
    }

    private inner class Making : MadeInPieces {
        override val pieces: Int
            get() {
                if (durationUs == UNKNOWN_US) return Int.MAX_VALUE
                val segmentUs = placeUs(1)
                return ((durationUs + segmentUs - 1) / segmentUs).toInt()
            }

        override fun placeUs(piece: Int): Long = piece * segmentSamples * MICROS / format.sampleRate

        override fun askedFor(piece: Int): Long {
            val tvUs = placeUs(piece)
            val sourceUs = timeline.sourceFor(tvUs)
            timeline.anchor(tvUs, sourceUs)
            if (timeline.cutsSilences) {
                Diag.log(
                    "cast",
                    "audio $label segment $piece is ${tvUs / MILLI}ms on the TV, ${sourceUs / MILLI}ms in the source"
                )
            }
            return sourceUs
        }

        override fun make(first: Int, sourceUs: Long, trustedEndUs: Long?, run: PieceRun) {
            val plan = TranscodePlan(format, framesPerSegment, first, label, sourceUs, durationUs, trustedEndUs)
            engine.transcode(plan, sinkFor(run))
        }

        override fun pastTheEnd(piece: Int, last: Int): ByteArray {
            val frame = silence ?: engine.silentFrame(format).also { silence = it }
            Diag.log("cast", "audio $label segment $piece is past the real end (segment $last); serving silence")
            return Fmp4Aac.segment(piece + 1, piece * segmentSamples, List(framesPerSegment) { frame })
        }
    }

    private fun sinkFor(run: PieceRun) = object : TranscodeSink {
        override fun stale() = run.stale()

        override fun waitWhileAhead(segment: Int) = run.waitWhileAhead(segment)

        override fun publish(segment: Int, bytes: ByteArray, tvEndUs: Long, sourceEndUs: Long) =
            run.publish(segment, bytes) { timeline.anchor(tvEndUs, sourceEndUs) }

        override fun ended(tvEndUs: Long) = run.ended { timeline.ended(tvEndUs) }
    }

    private fun aacLcConfig(rate: Int, channels: Int): ByteArray {
        val index = RATES.indexOf(rate)
        check(index >= 0) { "AAC cannot carry ${rate}Hz" }
        val v = (AAC_LC shl AOT_SHIFT) or (index shl RATE_SHIFT) or (channels shl CHANNEL_SHIFT)
        return byteArrayOf((v shr BYTE).toByte(), v.toByte())
    }

    private companion object {
        const val SEGMENT_SECONDS = 4.0
        const val MILLI = 1000
        const val MICROS = 1_000_000L
        const val AAC_LC = 2
        const val AOT_SHIFT = 11
        const val RATE_SHIFT = 7
        const val CHANNEL_SHIFT = 3
        const val BYTE = 8
        val RATES = listOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
    }
}
