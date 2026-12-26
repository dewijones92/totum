@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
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
import com.dewijones92.totum.theme.KidsBridge
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSeasideSea
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsStone
import com.dewijones92.totum.theme.KidsTunnel
import kotlin.math.sqrt

@Composable
internal fun BehindTheTrain(trip: Trip, air: Air) {
    val ahead = landOf(Place.MEADOW, air)
    val track = landOf(trip.from, air).track
    val duck = rememberPicture("🦆")
    val insets = WindowInsets.safeDrawing
    Spacer(
        Modifier.fillMaxSize().along(trip).drawWithCache {
            val rail = railAt(trip, insets)
            val water = riverPath(size)
            val hill = Hill(size, rail, ahead)
            onDrawBehind {
                river(water, duck)
                bridge(rail, track)
                tunnel(hill)
            }
        },
    )
}

@Composable
internal fun BeforeTheTrain(trip: Trip, air: Air) {
    val ahead = landOf(Place.MEADOW, air)
    val insets = WindowInsets.safeDrawing
    Spacer(
        Modifier.fillMaxSize().along(trip).drawWithCache {
            val hill = Hill(size, railAt(trip, insets), ahead)
            onDrawBehind {
                clipRect(left = hill.ways.first(), right = hill.ways.last()) { tunnel(hill) }
            }
        },
    )
}

@Composable
internal fun AnyTouchSkips(trip: Trip) = Spacer(
    Modifier.fillMaxSize().testTag(KIDS_JOURNEY_TAG).pointerInput(trip) {
        awaitPointerEventScope { awaitFirstDown(requireUnconsumed = false).consume() }
        trip.skip()
    },
)

private fun Modifier.along(trip: Trip) = graphicsLayer { translationX = trip.way.value * size.width }

private fun CacheDrawScope.railAt(trip: Trip, insets: WindowInsets): Float {
    val high = size.height - insets.getTop(this) - insets.getBottom(this)
    val wide = size.width - insets.getLeft(this, layoutDirection) - insets.getRight(this, layoutDirection)
    val wagon = wagonIn(wide, trip.aboard.size, tallestTrain(high.toDp()).toPx())
    return size.height - insets.getBottom(this) - wagon * RAIL
}

private class Hill(size: Size, val rail: Float, land: Land) {
    val stands = NEAR.heightAt(0.5f) * size.height
    val ways = listOf(-1f, 1f).map { side -> (MIDDLE + side * 0.6f) * size.width }
    val tall = minOf(size.height * 0.24f, size.width * 0.34f)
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
        land.mid.map { lerp(it, KidsShade, 0.1f) },
        startY = size.height * 0.24f,
        endY = size.height,
    )
    val leaf: List<Color> = land.leaf
    val trees = listOf(-0.36f to 0.5f, -0.12f to 0.38f, 0.14f to 0.52f, 0.36f to 0.42f, 0.02f to 0.66f, -0.3f to 0.72f)
        .map { (x, y) -> Offset((MIDDLE + x) * size.width, y * size.height) }
}

private fun DrawScope.tunnel(hill: Hill) {
    drawPath(hill.outline, hill.slope)
    hill.trees.forEachIndexed { nth, at -> tree(at, unitOf(size) * (0.2f + 0.04f * (nth % 3)), hill.leaf) }
    hill.ways.forEach { way ->
        arch(Offset(way, hill.rail), hill.tall * 1.16f, Brush.verticalGradient(KidsStone, startY = hill.stands))
        arch(Offset(way, hill.rail), hill.tall, Brush.verticalGradient(listOf(KidsTunnel, KidsTunnel)))
    }
}

private fun DrawScope.arch(foot: Offset, tall: Float, brush: Brush) {
    val half = tall * 0.46f
    drawRoundRect(brush, foot - Offset(half, tall), Size(half * 2, tall + half), CornerRadius(half))
    drawRect(brush, foot - Offset(half, tall - half), Size(half * 2, size.height - foot.y + tall - half))
}

private fun riverPath(size: Size) = Path().apply {
    fun at(x: Float) = (RIVER + x) * size.width
    val top = (NEAR.heightAt(RIVER) - 0.004f) * size.height
    moveTo(at(-0.1f), top)
    cubicTo(at(-0.16f), size.height * 0.82f, at(-0.12f), size.height * 0.9f, at(-0.24f), size.height)
    lineTo(at(0.24f), size.height)
    cubicTo(at(0.2f), size.height * 0.9f, at(0.1f), size.height * 0.84f, at(0.13f), top)
    close()
}

private fun DrawScope.river(water: Path, duck: ImageBitmap?) {
    drawPath(water, Brush.verticalGradient(KidsSeasideSea, startY = size.height * 0.72f))
    val thin = unitOf(size) * 0.008f
    listOf(-0.05f to 0.785f, 0.04f to 0.82f, -0.07f to 0.86f, 0.09f to 0.895f).forEach { (x, y) ->
        val from = Offset((RIVER + x - 0.03f) * size.width, y * size.height)
        drawLine(KidsLight, from, from + Offset(size.width * 0.06f, 0f), thin, StrokeCap.Round, alpha = 0.6f)
    }
    duck?.let { picture(it, Offset((RIVER + 0.02f) * size.width, size.height * 0.8f), unitOf(size) * 0.11f) }
}

private fun DrawScope.bridge(rail: Float, track: Color) {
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
private const val RIVER = -0.32f
