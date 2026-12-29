package com.dewijones92.totum.playback.cast

import android.content.Context
import android.media.MediaFormat
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MediaExtractorCompat
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.TrackSummary
import kotlin.math.roundToInt

/** The phone's own codecs convert pictures. Severe heat is when Android starts to slow the phone down by itself. */
internal class PhonePictureEngines(private val context: Context) : PictureEngines {
    private val power = context.getSystemService(PowerManager::class.java)

    override val tooHot: Boolean
        get() = (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE

    override fun open(mediaId: String, source: String, label: String): PictureEngine =
        if (Stills.typeOf(source) != null) {
            StillPictureEngine(source, label)
        } else {
            MediaCodecPictureEngine(context, source, label)
        }
}

@OptIn(markerClass = [UnstableApi::class])
internal class MediaCodecPictureEngine(
    private val context: Context,
    private val source: String,
    private val label: String,
    private val decoders: PictureDecoders = PictureDecoders(),
) : PictureEngine {
    /** Phones have few decoders and encoders, so a new run waits until the old one gave its own back. */
    private val oneAtATime = Any()
    private var waitedMs = 0L

    override val summary: String get() = "this phone"

    override fun probe(): PictureProbe {
        val extractor = castExtractor(context, source.toUri())
        try {
            val format = extractor.getTrackFormat(pictureTrack(extractor))
            Diag.log("cast", "dewidebug picture $label source: $format")
            return probeOf(format, longest(extractor))
        } finally {
            extractor.release()
        }
    }

    override fun convert(plan: ConvertPlan, sink: ConvertSink) {
        synchronized(oneAtATime) { while (!sink.stale() && !convertNow(plan, sink)) Unit }
    }

    /** False when a decoder broke down before the first picture, and it is worth another try. */
    private fun convertNow(plan: ConvertPlan, sink: ConvertSink): Boolean {
        val extractor = castExtractor(context, source.toUri())
        val run = orUndo(extractor::release) {
            PictureTranscode(
                plan,
                extractor,
                pictureTrack(extractor),
                sink,
                mayBreakOff = source.startsWith("http"),
                decoders,
            )
        }
        try {
            run.run()
        } catch (e: DecoderBroke) {
            val again = decoders.brokeDown(e.name) && run.gaveNothing
            Diag.warn("cast", "dewidebug picture $label: ${if (again) "tried again" else "given up"}: ${e.message}", e)
            if (!again) throw e
            return false
        } finally {
            run.close()
            waitedMs += run.keys.waitedMs
            Diag.log("cast", "dewidebug picture $label: ${run.keys}; ${waitedMs}ms for this film so far")
        }
        return true
    }

    override fun close() = Unit

    private fun pictureTrack(extractor: MediaExtractorCompat): Int {
        val mimes = (0 until extractor.trackCount).map { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
        val found = mimes.indexOfFirst { it?.startsWith("video/") == true }
        check(found >= 0) { "no picture that can be read in $label (${TrackSummary.of(mimes, seekable = null)})" }
        return found
    }

    private fun longest(extractor: MediaExtractorCompat): Long = (0 until extractor.trackCount)
        .mapNotNull { extractor.getTrackFormat(it).number(MediaFormat.KEY_DURATION) }
        .maxOrNull()?.takeIf { it > 0 } ?: UNKNOWN_US

    companion object {
        /** As it is seen: turned upright, and in the shape its dots give it, which on a DVD are not square. */
        fun probeOf(format: MediaFormat, durationUs: Long): PictureProbe {
            val dots = (format.whole(MediaFormat.KEY_PIXEL_ASPECT_RATIO_WIDTH) ?: 1).toDouble() /
                (format.whole(MediaFormat.KEY_PIXEL_ASPECT_RATIO_HEIGHT) ?: 1)
            val wide = ((format.whole(MediaFormat.KEY_WIDTH) ?: 0) * dots).roundToInt()
            val high = format.whole(MediaFormat.KEY_HEIGHT) ?: 0
            check(wide > 0 && high > 0) { "a picture without a size: $format" }
            val liesDown = (format.whole(MediaFormat.KEY_ROTATION) ?: 0) % HALF_TURN != 0
            return PictureProbe(
                format.getString(MediaFormat.KEY_MIME).orEmpty(),
                if (liesDown) high else wide,
                if (liesDown) wide else high,
                durationUs,
            )
        }

        private fun MediaFormat.whole(key: String): Int? = if (containsKey(key)) getInteger(key) else null

        private fun MediaFormat.number(key: String): Long? = if (containsKey(key)) getLong(key) else null

        private const val HALF_TURN = 180
    }
}
