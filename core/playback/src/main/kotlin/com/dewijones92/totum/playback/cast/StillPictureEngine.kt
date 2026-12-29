package com.dewijones92.totum.playback.cast

import android.graphics.BitmapFactory
import com.dewijones92.totum.common.Diag

/** A photo as a film, for a TV that takes no photos. The photo at [path] lies upright already. */
internal class StillPictureEngine(private val path: String, private val label: String) : PictureEngine {
    private val oneAtATime = Any()

    override val summary: String get() = "this phone, from a photo"

    override fun probe(): PictureProbe {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, size)
        check(size.outWidth > 0 && size.outHeight > 0) { "a photo that cannot be read" }
        return PictureProbe(size.outMimeType.orEmpty(), size.outWidth, size.outHeight, UNKNOWN_US)
    }

    override fun convert(plan: ConvertPlan, sink: ConvertSink) {
        synchronized(oneAtATime) { if (!sink.stale()) convertNow(plan, sink) }
    }

    private fun convertNow(plan: ConvertPlan, sink: ConvertSink) {
        val photo = checkNotNull(BitmapFactory.decodeFile(path)) { "a photo that cannot be read" }
        val encoder = PictureEncoder(plan.shape, sink, FPS)
        try {
            PictureCanvas(encoder.input, plan.shape.width, plan.shape.height).use { canvas ->
                canvas.takeIn(photo)
                Diag.log("cast", "dewidebug picture $label: a photo, encoded by ${encoder.name} as ${plan.shape}")
                sendOut(canvas, encoder, plan, sink)
            }
        } finally {
            encoder.close()
            Diag.log("cast", "dewidebug picture $label: ${encoder.keys}")
        }
    }

    private fun sendOut(canvas: PictureCanvas, encoder: PictureEncoder, plan: ConvertPlan, sink: ConvertSink) {
        for (atUs in FrameSchedule(plan.startUs, plan.endUs, FPS).rest()) {
            sink.waitWhileAhead()
            if (sink.stale()) return
            encoder.before(atUs)
            canvas.sendOut(atUs, black = false)
            encoder.given()
            encoder.drain()
        }
        encoder.end()
        while (!encoder.isDone && !sink.stale()) if (encoder.drain() == 0) Thread.sleep(IDLE_MS)
    }

    override fun close() = Unit

    private companion object {
        /** One a second goes out. An encoder that is told more spreads its bits over more. */
        const val FPS = 1
        const val IDLE_MS = 2L
    }
}
