@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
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
    private val sky: Sky,
) {
    class Sky(val horizon: Float, val rainbow: Rect)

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
        val horizon = sky.horizon * size.height
        val rainbow = stretch.map(sky.rainbow)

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
        private const val ROUND = 98f
        private const val PARKS = 1.25f
        private const val STEPS = 120

        val SIDEWAYS = MapPlan(
            sheet = Size(1280f, 800f),
            places = mapOf(
                null to Dot(0.258f, 0.83f),
                Stop.PATCH to Dot(0.158f, 0.44f),
                Stop.BAKERY to Dot(0.39f, 0.55f),
                Stop.FLIGHT to Dot(0.55f, 0.735f),
                Stop.PARTY to Dot(0.805f, 0.335f),
            ),
            water = Water(
                sea = "M700 172Q640 290 790 390T730 590T880 830H1300V172Z",
                island = "M860 290Q860 168 1050 168T1255 290T1070 412T860 290Z",
            ),
            ways = Ways(
                track = "M330 664C290 560 120 500 200 352C290 250 470 300 500 440C530 560 600 640 704 588",
                flight = "M738 548Q880 460 1000 330",
            ),
            stands = Stands(
                castle = Dot(0.42f, 0.98f),
                peaks = listOf(Dot(0.745f, 0.36f), Dot(0.9f, 0.36f), Dot(0.82f, 0.34f)),
                trees = listOf(
                    Dot(0.04f, 0.4f),
                    Dot(0.3f, 0.35f),
                    Dot(0.52f, 0.42f),
                    Dot(0.05f, 0.7f),
                    Dot(0.62f, 0.97f),
                ),
            ),
            sky = Sky(horizon = 0.215f, rainbow = Rect(320f, 14f, 900f, 366f)),
        )
        val UPRIGHT = MapPlan(
            sheet = Size(800f, 1280f),
            places = mapOf(
                null to Dot(0.53f, 0.725f),
                Stop.PATCH to Dot(0.8f, 0.592f),
                Stop.BAKERY to Dot(0.24f, 0.53f),
                Stop.FLIGHT to Dot(0.74f, 0.415f),
                Stop.PARTY to Dot(0.5f, 0.262f),
            ),
            water = Water(
                sea = "M-10 480Q150 420 330 460T620 440T830 480V250H-10Z",
                island = "M190 345Q190 235 400 235T610 345T400 455T190 345Z",
            ),
            ways = Ways(
                track = "M424 928C520 1010 700 900 640 758C560 660 290 800 192 678C160 560 420 610 592 531",
                flight = "M592 500Q600 400 470 345",
            ),
            stands = Stands(
                castle = Dot(0.86f, 0.8f),
                peaks = emptyList(),
                trees = listOf(
                    Dot(0.07f, 0.47f),
                    Dot(0.5f, 0.5f),
                    Dot(0.07f, 0.68f),
                    Dot(0.5f, 0.63f),
                ),
            ),
            sky = Sky(horizon = 0.2f, rainbow = Rect(196f, 118f, 604f, 552f)),
        )
    }
}
