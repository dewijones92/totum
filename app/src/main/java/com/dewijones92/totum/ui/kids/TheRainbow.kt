@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.dewijones92.totum.theme.KidsGold
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsRainbow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal fun DrawScope.rainbow(within: Rect, shares: List<Float>, seconds: Float? = null) {
    val band = within.height * BAND
    val outside = within.inflate(band * 0.45f)
    val thick = band * (shares.size + 0.9f)
    val whole = outside.deflate(thick / 2)
    drawArc(KidsLight, 180f, 180f, useCenter = false, whole.topLeft, whole.size, alpha = 0.8f, style = Stroke(thick))
    shares.forEachIndexed { nth, share ->
        val arc = within.deflate(band * (nth + 0.5f))
        val colour = KidsRainbow[nth]
        val line = Stroke(band * 0.98f)
        if (share < 1f) {
            drawArc(colour, 180f, 180f, useCenter = false, arc.topLeft, arc.size, alpha = PALE, style = line)
        }
        if (share > 0f) {
            drawArc(colour, 180f, 180f * share, useCenter = false, arc.topLeft, arc.size, style = line)
        }
    }
    if (seconds == null) return
    val now = shares.indexOfFirst { it < 1f }.takeIf { it >= 0 } ?: return
    val tip = tipOf(within.deflate(band * (now + 0.5f)), shares[now])
    drawCircle(KidsLight, band * (0.95f + 0.16f * sin(seconds * 3f)), tip)
    drawCircle(KidsRainbow[now], band * 0.66f, tip)
}

internal fun DrawScope.starsOn(within: Rect, shares: List<Float>, star: Path) {
    val band = within.height * BAND
    shares.forEachIndexed { nth, share ->
        val arc = within.deflate(band * (nth + 0.5f))
        repeat((share * STARS).toInt()) { at ->
            val middle = tipOf(arc, (at + 0.5f) / STARS)
            placed(star, middle, band * 0.62f, KidsLight)
            placed(star, middle, band * 0.46f, KidsGold)
        }
    }
}

internal fun DrawScope.glint(within: Rect, nth: Int, along: Float) {
    if (along <= 0f || along >= 1f) return
    val band = within.height * BAND
    val arc = within.deflate(band * (nth + 0.5f))
    val from = 180f * (1f + along) - GLINT / 2
    val line = Stroke(band * 0.98f)
    drawArc(KidsLight, from, GLINT, useCenter = false, arc.topLeft, arc.size, alpha = 0.8f, style = line)
}

internal fun tipOf(arc: Rect, share: Float): Offset {
    val angle = PI.toFloat() * (1f + share)
    return arc.center + Offset(cos(angle) * arc.width / 2, sin(angle) * arc.height / 2)
}

internal fun overTheSky(size: Size): Rect {
    val high = minOf(size.height * 0.42f, size.width * 0.42f)
    val wide = minOf(size.width * 0.88f, high * 3f)
    return Rect(Offset((size.width - wide) / 2, size.height * 0.09f), Size(wide, high * 2))
}

internal val NO_COLOURS = List(KidsRainbow.size) { 0f }
private const val BAND = 0.036f
private const val STARS = 12
private const val PALE = 0.24f
private const val GLINT = 16f
