package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag

/** A film that never had a sound. */
public class NoSoundInIt(public val durationUs: Long, what: String) : IllegalStateException(what)

/**
 * Silence for a film without a sound, because a device that is told of a sound waits for it. What has none by its
 * nature, a photo, says [lastsUs].
 */
internal class OrSilence(
    private val engine: AudioEngine,
    private val lastsUs: Long? = null,
) : AudioEngine by engine {
    @Volatile private var without: NoSoundInIt? = null

    val isSilent: Boolean get() = without != null

    /** Silence alone is nothing to play. */
    fun refuseUnless(hasAPicture: Boolean) {
        without?.let { if (!hasAPicture) throw it }
    }

    override fun probe(): AudioProbe = try {
        lastsUs?.let { throw NoSoundInIt(it, "a photo") }
        engine.probe()
    } catch (e: NoSoundInIt) {
        Diag.log("cast", "dewidebug ${e.message}; silence goes with its picture")
        without = e
        AudioProbe(RATE, CHANNELS, e.durationUs)
    }

    override fun transcode(plan: TranscodePlan, sink: TranscodeSink) {
        if (!isSilent) return engine.transcode(plan, sink)
        val frame = engine.silentFrame(plan.format)
        val pieceUs = plan.samplesToUs(plan.segmentSamples)
        val pieces = (plan.durationUs + pieceUs - 1) / pieceUs
        val end = if (plan.durationUs == UNKNOWN_US) Int.MAX_VALUE else pieces.toInt()
        var piece = plan.first
        while (piece < end && !sink.stale()) {
            val bytes = Fmp4Aac.segment(piece + 1, piece * plan.segmentSamples, List(plan.framesPerSegment) { frame })
            piece++
            val untilUs = plan.samplesToUs(piece * plan.segmentSamples)
            sink.publish(piece - 1, bytes, untilUs, untilUs)
            sink.waitWhileAhead(piece)
        }
        if (!sink.stale()) sink.ended(plan.samplesToUs(piece * plan.segmentSamples))
    }

    private companion object {
        const val RATE = 48_000
        const val CHANNELS = 2
    }
}
