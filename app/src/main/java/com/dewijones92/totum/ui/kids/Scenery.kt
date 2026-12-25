@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMoon
import com.dewijones92.totum.theme.KidsSun
import kotlin.math.sin

@Composable
internal fun Scenery(place: Place, night: Boolean, clock: FloatState, modifier: Modifier = Modifier) {
    val land = remember(place, night) { landOf(place, night) }
    val far = when (place) {
        Place.VALLEY -> rememberPicture("🌋")
        Place.SEASIDE -> rememberPicture("⛵")
        Place.MEADOW -> null
    }
    Box(modifier.clipToBounds()) {
        Sky(land, night)
        SkyInMotion(land, night, clock)
        FarAway(land, place, far.takeIf { place == Place.VALLEY })
        if (place == Place.SEASIDE) Boat(far, clock)
        Ground(land)
        Flowers(land, clock)
    }
}

@Composable
private fun Sky(land: Land, night: Boolean) = Spacer(
    Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val sky = Brush.verticalGradient(land.sky, endY = size.height * 0.75f)
        val round = sunIn(size)
        val light = Brush.radialGradient(
            listOf(KidsLight, if (night) KidsMoon else KidsSun),
            center = round.middle - Offset(round.radius * 0.3f, round.radius * 0.3f),
            radius = round.radius * 1.3f,
        )
        onDrawBehind {
            drawRect(sky)
            for (ring in 4 downTo 1) {
                drawCircle(if (night) KidsMoon else KidsSun, round.radius * (1f + ring * 0.45f), round.middle, 0.1f)
            }
            drawCircle(light, round.radius, round.middle)
        }
    },
)

@Composable
private fun SkyInMotion(land: Land, night: Boolean, clock: FloatState) {
    val cloud = remember { cloudPath() }
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val seconds = clock.floatValue
            if (night) stars(seconds) else rays(seconds)
            CLOUDS.forEachIndexed { nth, (x, y, wide) ->
                val across = (x + seconds * 0.006f * (nth + 1)) % 1.3f - 0.15f
                val alpha = if (night) 0.5f else 0.92f - nth * 0.14f
                placed(cloud, Offset(across * size.width, y * size.height), wide * unitOf(size), land.cloud, alpha)
            }
        },
    )
}

@Composable
private fun FarAway(land: Land, place: Place, volcano: ImageBitmap?) = Spacer(
    Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val ridge = if (place == Place.SEASIDE) SEA else HILLS[0]
        val path = ridge.path(size)
        val brush = Brush.verticalGradient(land.far, startY = ridge.top(size))
        val unit = unitOf(size)
        onDrawBehind {
            drawPath(path, brush)
            volcano?.let {
                val foot = ridge.heightAt(0.22f) * size.height
                picture(it, Offset(size.width * 0.22f, foot + unit * 0.05f), unit * 0.42f)
            }
        }
    },
)

@Composable
private fun Boat(boat: ImageBitmap?, clock: FloatState) = Spacer(
    Modifier.fillMaxSize().graphicsLayer().drawBehind {
        val seconds = clock.floatValue
        val unit = unitOf(size)
        val across = (0.3f + seconds * 0.008f) % 1.3f - 0.15f
        val afloat = Offset(across * size.width, size.height * 0.53f + sin(seconds * 1.4f) * unit * 0.006f)
        boat?.let { rotate(sin(seconds) * 3f, afloat) { picture(it, afloat, unit * 0.17f) } }
    },
)

@Composable
private fun Ground(land: Land) = Spacer(
    Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val (mid, near) = HILLS.drop(1)
        val midPath = mid.path(size)
        val nearPath = near.path(size)
        val midBrush = Brush.verticalGradient(land.mid, startY = mid.top(size))
        val nearBrush = Brush.verticalGradient(land.near, startY = near.top(size))
        val unit = unitOf(size)
        onDrawBehind {
            drawPath(midPath, midBrush)
            TREES.forEach { (x, tall) ->
                tree(Offset(x * size.width, mid.heightAt(x) * size.height + unit * 0.01f), tall * unit, land.leaf)
            }
            drawPath(nearPath, nearBrush)
        }
    },
)

@Composable
private fun Flowers(land: Land, clock: FloatState) = Spacer(
    Modifier.fillMaxSize().graphicsLayer().drawBehind {
        val seconds = clock.floatValue
        val unit = unitOf(size)
        repeat(FLOWERS) { nth ->
            val x = (nth * 37 % 100) / 100f
            val foot = HILLS[2].heightAt(x) + 0.03f + 0.035f * (nth % 3)
            flower(
                at = Offset(x * size.width, foot * size.height),
                tall = unit * 0.026f,
                petal = land.petals[nth % land.petals.size],
                sway = sin(seconds * 1.4f + nth) * 7f,
            )
        }
    },
)

internal fun DrawScope.picture(picture: ImageBitmap, foot: Offset, side: Float) {
    if (side < 1f) return
    drawImage(
        image = picture,
        dstOffset = IntOffset((foot.x - side / 2).toInt(), (foot.y - side).toInt()),
        dstSize = IntSize(side.toInt(), side.toInt()),
        filterQuality = FilterQuality.Medium,
    )
}

private fun DrawScope.stars(seconds: Float) = repeat(STARS) { nth ->
    val at = Offset((nth * 73 % 101) / 101f * size.width, (nth * 41 % 97) / 97f * size.height * 0.5f)
    val twinkle = sin(seconds * 1.3f + nth)
    drawCircle(KidsLight, (1 + nth % 3) * unitOf(size) * 0.0024f, at, alpha = 0.4f + 0.5f * twinkle * twinkle)
}

private fun DrawScope.rays(seconds: Float) {
    val round = sunIn(size)
    repeat(RAYS) { nth ->
        rotate(nth * 360f / RAYS + seconds * 4f, round.middle) {
            drawRoundRect(
                color = KidsSun,
                topLeft = round.middle + Offset(round.radius * 1.25f, -round.radius * 0.07f),
                size = Size(round.radius * 0.42f, round.radius * 0.14f),
                cornerRadius = CornerRadius(round.radius * 0.07f),
                alpha = 0.5f,
            )
        }
    }
}

private class Orb(val middle: Offset, val radius: Float)

private fun sunIn(size: Size) = Orb(Offset(size.width * 0.15f, size.height * 0.16f), unitOf(size) * 0.085f)

private fun unitOf(size: Size) = minOf(size.width, size.height * 0.62f)

private val HILLS = listOf(
    Ridge(level = 0.5f, swell = 0.03f, waves = 2.2f, phase = 0.4f),
    Ridge(level = 0.59f, swell = 0.035f, waves = 1.6f, phase = 2.1f),
    Ridge(level = 0.74f, swell = 0.025f, waves = 1.9f, phase = 0.9f),
)
private val SEA = Ridge(level = 0.47f, swell = 0f, waves = 1f, phase = 0f)
private val CLOUDS = listOf(Triple(0.72f, 0.1f, 0.13f), Triple(0.45f, 0.19f, 0.1f), Triple(0.84f, 0.28f, 0.075f))
private val TREES = listOf(0.1f to 0.24f, 0.27f to 0.18f, 0.9f to 0.27f, 0.74f to 0.18f)
private const val FLOWERS = 11
private const val STARS = 46
private const val RAYS = 12
