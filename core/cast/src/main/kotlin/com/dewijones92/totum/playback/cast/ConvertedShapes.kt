package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.LinkCarries
import kotlin.math.roundToInt

/** What a picture may become, best first. Never larger than it is. */
internal object ConvertedShapes {

    fun of(source: PictureProbe, maxHeight: Int, measuredKbps: Int? = null): List<ConvertedShape> {
        val offered = RUNGS.filter { it.height <= maxHeight }.ifEmpty { listOf(RUNGS.last()) }
            .map { shapeOf(source, it) }
            .asReversed().distinctBy { it.width to it.height }.asReversed()
        if (measuredKbps == null) return offered
        return offered.filter { LinkCarries.fits(it.kbps, measuredKbps) }.ifEmpty { listOf(offered.last()) }
    }

    /** The height to ask for after [shape], or null where nothing is below it. */
    fun below(shape: ConvertedShape): Int? = RUNGS.map { it.height }.firstOrNull { it < shape.rung }

    private fun shapeOf(source: PictureProbe, rung: Rung): ConvertedShape {
        val long = maxOf(source.width, source.height)
        val short = minOf(source.width, source.height)
        // A film shot upright is held against the height of the TV, any other against the box of its rung.
        val scale = if (source.height > source.width) {
            rung.height.toDouble() / long
        } else {
            minOf(rung.width.toDouble() / long, rung.height.toDouble() / short)
        }.coerceAtMost(1.0)
        return ConvertedShape(
            width = even(source.width * scale),
            height = even(source.height * scale),
            rung = rung.height,
            mostFps = if (rung.height > HD) FILM_FPS else SMOOTH_FPS,
            kbps = ONE_PASS * LinkCarries.usualKbps(rung.height),
        )
    }

    private fun even(size: Double): Int = ((size / 2).roundToInt() * 2).coerceAtLeast(2)

    private class Rung(val width: Int, val height: Int)

    const val LOWEST = 480
    private const val HD = 720
    private const val FILM_FPS = 30
    private const val SMOOTH_FPS = 60

    /** An encoder in a phone works in one pass and is less thrifty than the one of a website. */
    private const val ONE_PASS = 2
    private val RUNGS = listOf(Rung(1920, 1080), Rung(1280, HD), Rung(854, LOWEST))
}
