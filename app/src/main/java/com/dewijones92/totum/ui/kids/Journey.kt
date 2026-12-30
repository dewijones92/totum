@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.theme.KidsBridge
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsStone
import com.dewijones92.totum.theme.KidsTunnel
import kotlin.math.sqrt

@Composable
internal fun BehindTheTrain(trip: Trip, stage: Stage, air: Air) {
    val ahead = landOf(Place.MEADOW, air)
    val track = landOf(trip.from, air).track
    val water = landOf(Place.SEASIDE, air).far
    val duck = rememberPicture("🦆")
    val lift by remember(trip, stage) { derivedStateOf { trip.shot(stage).lift } }
    val insets = WindowInsets.safeDrawing
    Spacer(
        Modifier.fillMaxSize().along(trip).drawWithCache {
            val bottom = size.height - insets.getBottom(this)
            val bed = riverPath(size)
            val hill = Hill(size, stage, bottom, ahead)
            onDrawBehind {
                river(bed, water, duck)
                bridge(bottom - lift, track)
                tunnel(hill)
            }
        },
    )
}

@Composable
internal fun BeforeTheTrain(trip: Trip, stage: Stage, air: Air) {
    val ahead = landOf(Place.MEADOW, air)
    val insets = WindowInsets.safeDrawing
    Spacer(
        Modifier.fillMaxSize().along(trip).drawWithCache {
            val hill = Hill(size, stage, size.height - insets.getBottom(this), ahead)
            onDrawBehind {
                clipRect(left = hill.ways.first(), right = hill.ways.last()) { tunnel(hill) }
                darkness(hill)
            }
        },
    )
}

@Composable
internal fun AnyTouchSkips(trip: Trip) = Spacer(
    Modifier.fillMaxSize().testTag(KIDS_JOURNEY_TAG).pointerInput(trip) {
        awaitPointerEventScope { awaitFirstDown(requireUnconsumed = false).consume() }
        Diag.log(KidsCorner.TAG, "a touch ends the journey")
        trip.skip()
    },
)

private fun Modifier.along(trip: Trip) = graphicsLayer { translationX = trip.way.value * size.width }

private class Hill(size: Size, stage: Stage, bottom: Float, land: Land) {
    private val near = stage.close(wagons = 2)
    val rail = bottom - near.lift
    val stands = NEAR.heightAt(0.5f) * size.height
    val ways = listOf(-1f, 1f).map { side -> (MIDDLE + side * 0.6f) * size.width }
    val tall = near.unit * 1.45f
    val outline = Path().apply {
        fun at(x: Float) = (MIDDLE + x) * size.width
        val top = size.height * 0.26f
        moveTo(at(-0.77f), size.height)
        cubicTo(at(-0.6f), size.height * 0.45f, at(-0.55f), top, at(-0.3f), top)
        cubicTo(at(-0.1f), top, at(0.1f), top * 0.86f, at(0.3f), top)
        cubicTo(at(0.55f), top, at(0.6f), size.height * 0.45f, at(0.77f), size.height)
        close()
    }
    val slope = Brush.verticalGradient(
        land.mid.map { lerp(it, land.leaf.last(), 0.12f) },
        startY = size.height * 0.24f,
        endY = size.height,
    )
    val leaf: List<Color> = land.leaf
    val snow: Color? = land.snow
    val trees = listOf(-0.36f to 0.5f, -0.12f to 0.38f, 0.14f to 0.52f, 0.36f to 0.42f, 0.02f to 0.66f, -0.3f to 0.72f)
        .map { (x, y) -> Offset((MIDDLE + x) * size.width, y * size.height) }
}

private fun DrawScope.tunnel(hill: Hill) {
    drawPath(hill.outline, hill.slope)
    hill.trees.forEachIndexed { nth, at -> tree(at, unitOf(size) * (0.2f + 0.04f * (nth % 3)), hill.leaf, hill.snow) }
    hill.ways.forEach { way ->
        arch(Offset(way, hill.rail), hill.tall * 1.16f, Brush.verticalGradient(KidsStone, startY = hill.stands))
        arch(Offset(way, hill.rail), hill.tall, Brush.verticalGradient(listOf(KidsTunnel, KidsTunnel)))
    }
}

private fun DrawScope.darkness(hill: Hill) {
    val dusk = listOf(KidsTunnel.copy(alpha = 0f), KidsTunnel)
    hill.ways.zip(listOf(-1f, 1f)).forEach { (way, side) ->
        val edge = way + side * hill.tall * HALF_AN_ARCH
        val deeper = Brush.horizontalGradient(dusk, startX = edge, endX = way)
        clipRect(left = minOf(edge, way), right = maxOf(edge, way)) { arch(Offset(way, hill.rail), hill.tall, deeper) }
    }
}

internal fun DrawScope.arch(foot: Offset, tall: Float, brush: Brush) {
    val half = tall * HALF_AN_ARCH
    drawRoundRect(brush, foot - Offset(half, tall), Size(half * 2, half * 2), CornerRadius(half))
    drawRect(brush, foot - Offset(half, tall - half), Size(half * 2, tall - half + tall * 0.05f))
}

internal fun riverPath(size: Size) = Path().apply {
    fun at(x: Float) = (RIVER + x) * size.width
    val top = (NEAR.heightAt(RIVER) - 0.004f) * size.height
    moveTo(at(-0.1f), top)
    cubicTo(at(-0.16f), size.height * 0.82f, at(-0.12f), size.height * 0.9f, at(-0.24f), size.height)
    lineTo(at(0.24f), size.height)
    cubicTo(at(0.2f), size.height * 0.9f, at(0.1f), size.height * 0.84f, at(0.13f), top)
    close()
}

internal fun DrawScope.river(bed: Path, water: List<Color>, duck: ImageBitmap?) {
    drawPath(bed, Brush.verticalGradient(water, startY = size.height * 0.72f))
    val thin = unitOf(size) * 0.008f
    listOf(-0.05f to 0.785f, 0.04f to 0.82f, -0.07f to 0.86f, 0.09f to 0.895f).forEach { (x, y) ->
        val from = Offset((RIVER + x - 0.03f) * size.width, y * size.height)
        drawLine(KidsLight, from, from + Offset(size.width * 0.06f, 0f), thin, StrokeCap.Round, alpha = 0.6f)
    }
    duck?.let { picture(it, Offset((RIVER + 0.02f) * size.width, size.height * 0.8f), unitOf(size) * 0.11f) }
}

internal fun DrawScope.bridge(rail: Float, track: Color) {
    val half = size.width * 0.32f
    val high = minOf(size.height * 0.17f, size.width * 0.3f)
    val middle = Offset(RIVER * size.width, rail)
    val iron = Brush.verticalGradient(KidsBridge, startY = rail - high, endY = rail)
    val thick = unitOf(size) * 0.03f
    drawArc(
        brush = iron,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = middle - Offset(half, high),
        size = Size(half * 2, high * 2),
        style = Stroke(thick, cap = StrokeCap.Round),
    )
    listOf(-0.75f, -0.5f, -0.25f, 0f, 0.25f, 0.5f, 0.75f).forEach { x ->
        val foot = middle + Offset(x * half, 0f)
        drawLine(iron, foot - Offset(0f, high * sqrt(1f - x * x)), foot, strokeWidth = thick * 0.45f)
    }
    drawRect(track, middle - Offset(half, 0f), Size(half * 2, thick))
}

internal const val KIDS_JOURNEY_TAG = "kids-journey"
private const val MIDDLE = 0.5f - Trip.INSIDE
internal const val RIVER = -0.32f
private const val HALF_AN_ARCH = 0.46f
