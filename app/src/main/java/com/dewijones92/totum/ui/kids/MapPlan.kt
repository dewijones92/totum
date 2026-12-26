@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.vector.PathParser
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Stop

internal class MapPlan(
    private val sheet: Size,
    val places: Map<Stop?, Dot>,
    private val water: Water,
    private val ways: Ways,
    private val stands: Stands,
) {
    class Water(val sea: String, val island: String)

    class Ways(val track: String, val flight: String)

    class Stands(val castle: Dot, val peaks: List<Dot>, val trees: List<Dot>)

    fun on(size: Size) = MapOn(size)

    inner class MapOn(val size: Size) {
        private val stretch = Matrix().apply { scale(size.width / sheet.width, size.height / sheet.height) }
        private val flying = measured(ways.flight)
        private val rails = measured(ways.track)
        private val parked = places.keys.associateWith(::parkedAt)
        val unit = minOf(size.width / sheet.width, size.height / sheet.height)
        val round get() = ROUND * unit
        val sea = path(water.sea)
        val island = path(water.island)
        val track = path(ways.track)
        val flight = path(ways.flight)
        val peaks = stands.peaks.map(::spot)
        val trees = stands.trees.map(::spot)
        val castle = spot(stands.castle)

        fun middle(stop: Stop?): Offset = spot(places.getValue(stop))

        fun parked(stop: Stop?): Float = parked.getValue(if (stop == Stop.PARTY) Stop.FLIGHT else stop)

        fun engine(along: Float): Offset = rails.getPosition(along * rails.length)

        fun goesRight(along: Float): Boolean = rails.getTangent(along * rails.length).x >= 0f

        fun plane(along: Float): Offset = flying.getPosition(along * flying.length)

        private fun spot(at: Dot) = Offset(at.x * size.width, at.y * size.height)

        private fun path(line: String): Path =
            PathParser().parsePathString(line).toPath().apply { transform(stretch) }

        private fun measured(line: String) = PathMeasure().apply { setPath(path(line), forceClosed = false) }

        private fun parkedAt(stop: Stop?): Float {
            val middle = spot(places.getValue(stop))
            val away = ROUND * PARKS * minOf(size.width / sheet.width, size.height / sheet.height)
            val steps = (0..STEPS).map { it / STEPS.toFloat() }
            val nearest = steps.minBy { (engine(it) - middle).getDistance() }
            val clear = steps.filter { (engine(it) - middle).getDistance() > away }
            return clear.firstOrNull { it > nearest } ?: clear.lastOrNull { it < nearest } ?: nearest
        }
    }

    companion object {
        private const val ROUND = 110f
        private const val PARKS = 1.25f
        private const val STEPS = 120

        val SIDEWAYS = MapPlan(
            sheet = Size(1280f, 800f),
            places = mapOf(
                null to Dot(0.258f, 0.815f),
                Stop.PATCH to Dot(0.17f, 0.34f),
                Stop.BAKERY to Dot(0.39f, 0.52f),
                Stop.FLIGHT to Dot(0.608f, 0.74f),
                Stop.PARTY to Dot(0.82f, 0.36f),
            ),
            water = Water(
                sea = "M640 -10Q600 150 760 260T700 520T860 830H1300V-10Z",
                island = "M880 250Q880 90 1060 90T1262 260T1090 450T880 250Z",
            ),
            ways = Ways(
                track = "M330 652C300 520 140 450 218 272C330 180 470 240 500 416C540 560 640 640 770 592",
                flight = "M800 560Q900 500 1010 390",
            ),
            stands = Stands(
                castle = Dot(0.09f, 0.93f),
                peaks = listOf(Dot(0.745f, 0.3f), Dot(0.91f, 0.3f), Dot(0.825f, 0.28f)),
                trees = listOf(
                    Dot(0.05f, 0.24f),
                    Dot(0.45f, 0.17f),
                    Dot(0.33f, 0.15f),
                    Dot(0.05f, 0.62f),
                    Dot(0.47f, 0.84f),
                    Dot(0.37f, 0.97f),
                    Dot(0.26f, 0.57f),
                ),
            ),
        )
        val UPRIGHT = MapPlan(
            sheet = Size(800f, 1280f),
            places = mapOf(
                null to Dot(0.27f, 0.79f),
                Stop.PATCH to Dot(0.74f, 0.66f),
                Stop.BAKERY to Dot(0.26f, 0.53f),
                Stop.FLIGHT to Dot(0.72f, 0.41f),
                Stop.PARTY to Dot(0.5f, 0.17f),
            ),
            water = Water(
                sea = "M-10 470Q150 410 330 450T620 430T830 470V-10H-10Z",
                island = "M130 220Q130 60 400 60T670 220T400 380T130 220Z",
            ),
            ways = Ways(
                track = "M216 1011C240 900 640 1010 592 845C540 700 240 800 208 678C190 540 420 590 576 525",
                flight = "M576 490Q600 350 440 260",
            ),
            stands = Stands(
                castle = Dot(0.62f, 0.9f),
                peaks = listOf(Dot(0.3f, 0.17f), Dot(0.7f, 0.17f), Dot(0.5f, 0.13f)),
                trees = listOf(
                    Dot(0.07f, 0.45f),
                    Dot(0.5f, 0.47f),
                    Dot(0.93f, 0.55f),
                    Dot(0.07f, 0.7f),
                    Dot(0.92f, 0.82f),
                ),
            ),
        )
    }
}
