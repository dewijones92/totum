@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.theme.KidsLamp
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMoon
import com.dewijones92.totum.theme.KidsNightFar
import com.dewijones92.totum.theme.KidsNightSky
import com.dewijones92.totum.theme.KidsRainbow
import com.dewijones92.totum.theme.KidsStarDim
import com.dewijones92.totum.theme.KidsTrunk
import com.dewijones92.totum.theme.KidsTunnel
import com.dewijones92.totum.theme.KidsWagons

@Composable
internal fun MarketNight() = Spacer(
    Modifier.fillMaxSize().graphicsLayer().drawBehind {
        val unit = unitOf(size)
        val ground = size.height * 0.56f
        drawRect(Brush.verticalGradient(KidsNightSky, endY = ground))
        repeat(STARS) { nth ->
            val at = Offset((nth * 73 % 101) / 101f * size.width, (nth * 41 % 97) / 97f * size.height * 0.36f)
            drawCircle(KidsMoon, unit * (0.003f + nth % 3 * 0.0015f), at, alpha = 0.8f)
        }
        drawCircle(KidsMoon, unit * 0.075f, Offset(size.width * 0.86f, size.height * 0.1f))
        drawRect(KidsNightFar[0], Offset(0f, ground), Size(size.width, size.height - ground))
        cobbles(ground, unit)
        val stalls = (size.width / (unit * 0.5f)).toInt().coerceIn(2, 5)
        repeat(stalls) { nth -> stall(Offset((nth + 0.5f) / stalls * size.width, ground + unit * 0.05f), unit, nth) }
        val high = size.height * 0.14f
        listOf(-0.04f, 0.32f, 0.68f, 1.04f).zipWithNext { from, to ->
            lanterns(Offset(size.width * from, high), Offset(size.width * to, high), unit * 0.1f, 3, unit * 0.045f)
        }
    },
)

private fun DrawScope.cobbles(from: Float, unit: Float) = repeat(COBBLES) { nth ->
    val at = Offset((nth * 37 % 53) / 53f * size.width, from + (nth * 29 % 47) / 47f * (size.height - from))
    val stone = Size(unit * 0.09f, unit * 0.035f)
    drawRoundRect(KidsNightFar[1], at, stone, CornerRadius(stone.height / 2))
}

private fun DrawScope.stall(foot: Offset, unit: Float, nth: Int) {
    val wide = unit * 0.4f
    val left = foot.x - wide / 2
    val top = foot.y - unit * 0.3f
    drawRect(KidsTunnel, Offset(left + wide * 0.06f, top), Size(wide * 0.88f, unit * 0.3f), alpha = 0.55f)
    drawCircle(KidsLamp[0], unit * 0.12f, Offset(foot.x, top + unit * 0.13f), alpha = 0.35f)
    drawRect(KidsTrunk, Offset(left, foot.y - unit * 0.1f), Size(wide, unit * 0.1f))
    val colour = KidsWagons[nth % KidsWagons.size].first()
    val stripe = wide * 1.1f / STRIPES
    repeat(STRIPES) { at ->
        val corner = Offset(foot.x - wide * 0.55f + stripe * at, top - unit * 0.03f)
        val shade = if (at % 2 == 0) colour else KidsLight
        drawRect(shade, corner, Size(stripe + 1f, unit * 0.07f), alpha = 0.9f)
        drawCircle(shade, stripe / 2, corner + Offset(stripe / 2, unit * 0.07f), alpha = 0.9f)
    }
}

@Composable
internal fun Lantern(colour: Color?, side: Dp, modifier: Modifier = Modifier, lit: Boolean = true) =
    Spacer(modifier.size(side).drawBehind { lantern(colour, lit) })

private fun DrawScope.lantern(colour: Color?, lit: Boolean) {
    val body = Size(size.width * 0.8f, size.height * 0.62f)
    val corner = Offset(size.width * 0.1f, size.height * 0.16f)
    val shade = colour ?: KidsStarDim
    if (lit && colour != null) drawCircle(colour, size.width * 0.5f, alpha = 0.28f)
    val cap = Size(size.width * 0.36f, size.height * 0.09f)
    drawRect(KidsTrunk, Offset(center.x - cap.width / 2, corner.y - cap.height * 0.6f), cap)
    drawRect(KidsTrunk, Offset(center.x - cap.width / 2, corner.y + body.height - cap.height * 0.4f), cap)
    drawLine(shade, Offset(center.x, corner.y + body.height), Offset(center.x, size.height), size.width * 0.07f)
    if (colour == null) {
        drawOval(KidsTunnel, corner, body, alpha = 0.5f)
        drawOval(KidsStarDim, corner, body, style = Stroke(size.width * 0.035f))
        return
    }
    drawOval(colour, corner, body)
    listOf(0.56f, 0.16f).forEach { share ->
        val inner = Size(body.width * share, body.height)
        val left = Offset(center.x - inner.width / 2, corner.y)
        drawOval(KidsLight, left, inner, alpha = 0.45f, style = Stroke(size.width * 0.02f))
    }
    drawOval(KidsLight, corner + Offset(body.width * 0.2f, body.height * 0.2f), body * 0.2f, alpha = 0.6f)
}

internal val MIXED = listOf(KidsRainbow[1], KidsRainbow[3], KidsRainbow[5])
private const val STARS = 34
private const val COBBLES = 40
private const val STRIPES = 6
