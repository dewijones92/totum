@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import com.dewijones92.totum.theme.KidsEveningSun
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMoon
import com.dewijones92.totum.theme.KidsRainbow
import com.dewijones92.totum.theme.KidsSun
import kotlin.math.sin

@Composable
internal fun Sky(land: Land, air: Air) = Spacer(
    Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val sky = Brush.verticalGradient(land.sky, endY = size.height * 0.75f)
        val round = sunIn(size)
        val shines = shining(air)
        val light = Brush.radialGradient(
            listOf(KidsLight, shines),
            center = round.middle - Offset(round.radius * 0.3f, round.radius * 0.3f),
            radius = round.radius * 1.3f,
        )
        onDrawBehind {
            drawRect(sky)
            for (ring in 4 downTo 1) {
                drawCircle(shines, round.radius * (1f + ring * 0.45f), round.middle, 0.1f)
            }
            drawCircle(light, round.radius, round.middle)
        }
    },
)

@Composable
internal fun SkyInMotion(land: Land, air: Air, clock: FloatState) {
    val cloud = remember { cloudPath() }
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val seconds = clock.floatValue
            if (air.night) stars(seconds) else rays(seconds, shining(air))
            CLOUDS.forEachIndexed { nth, (x, y, wide) ->
                val across = (x + seconds * 0.006f * (nth + 1)) % 1.3f - 0.15f
                val alpha = if (air.night) 0.5f else 0.92f - nth * 0.14f
                placed(cloud, Offset(across * size.width, y * size.height), wide * unitOf(size), land.cloud, alpha)
            }
        },
    )
}

@Composable
internal fun Rainbow() = Spacer(
    Modifier.fillMaxSize().graphicsLayer().drawBehind {
        val band = unitOf(size) * 0.022f
        KidsRainbow.forEachIndexed { nth, colour ->
            val reach = size.width * 0.46f - band * nth
            drawArc(
                color = colour,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(size.width * 0.56f - reach, size.height * 0.5f - minOf(reach, size.height * 0.44f)),
                size = Size(reach * 2, minOf(reach, size.height * 0.44f) * 2),
                alpha = 0.6f,
                style = Stroke(band * 1.05f),
            )
        }
    },
)

private fun DrawScope.stars(seconds: Float) = repeat(STARS) { nth ->
    val at = Offset((nth * 73 % 101) / 101f * size.width, (nth * 41 % 97) / 97f * size.height * 0.5f)
    val twinkle = sin(seconds * 1.3f + nth)
    drawCircle(KidsLight, (1 + nth % 3) * unitOf(size) * 0.0024f, at, alpha = 0.4f + 0.5f * twinkle * twinkle)
}

private fun shining(air: Air) = when {
    air.night -> KidsMoon
    air.weather == Weather.EVENING -> KidsEveningSun
    else -> KidsSun
}

private fun DrawScope.rays(seconds: Float, sun: Color) {
    val round = sunIn(size)
    repeat(RAYS) { nth ->
        rotate(nth * 360f / RAYS + seconds * 4f, round.middle) {
            drawRoundRect(
                color = sun,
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

private val CLOUDS = listOf(Triple(0.72f, 0.1f, 0.13f), Triple(0.45f, 0.19f, 0.1f), Triple(0.84f, 0.28f, 0.075f))
private const val STARS = 46
private const val RAYS = 12
