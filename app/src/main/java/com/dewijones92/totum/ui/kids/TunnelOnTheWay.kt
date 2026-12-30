@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.dewijones92.totum.theme.KidsLamp
import com.dewijones92.totum.theme.KidsStone
import com.dewijones92.totum.theme.KidsTunnel
import kotlin.math.abs

private class Bore(track: Track) {
    val unit = track.unit
    val long = track.board.wide * 0.95f
    val at = Offset(-long, track.rail - unit * 1.95f)
    val size = Size(long, unit * 2.1f)
    val round = CornerRadius(unit * 0.95f)
    private val rail = track.rail
    val lights = listOf(0.2f, 0.5f, 0.8f).map { Offset(-long * it, rail - unit * 1.2f) }
}

@Composable
internal fun TunnelBehind(on: OnTrack, nth: Int) {
    val track = on.track
    val met = track.driving.ride.meets[nth]
    val light = rememberPicture(met.who.drawn)
    Spacer(
        Modifier.fillMaxSize().passing { track.across(met) }.drawWithCache {
            val bore = Bore(track)
            val hill = hillOver(bore, size)
            val slope = Brush.verticalGradient(on.land.mid, startY = bore.at.y - bore.unit, endY = size.height)
            val stone = Brush.verticalGradient(KidsStone, startY = bore.at.y, endY = track.rail)
            val rim = Offset(bore.unit, bore.unit) * 0.13f
            onDrawBehind {
                drawPath(hill, slope)
                listOf(0.18f, 0.44f, 0.7f, 0.9f).forEachIndexed { tree, x ->
                    val foot = Offset(-bore.long * x, bore.at.y - bore.unit * (0.34f - 0.1f * (tree % 2)))
                    tree(foot, bore.unit * (0.8f + 0.2f * (tree % 2)), on.land.leaf, on.land.snow)
                }
                drawRoundRect(
                    brush = stone,
                    topLeft = bore.at - rim,
                    size = Size(bore.size.width + rim.x * 2, bore.size.height + rim.y),
                    cornerRadius = CornerRadius(bore.unit * 1.08f),
                )
                drawRoundRect(KidsTunnel, bore.at, bore.size, bore.round)
            }
        },
    )
    Spacer(
        Modifier.fillMaxSize().passing { track.across(met) }.drawBehind {
            val bore = Bore(track)
            bore.lights.forEach { at -> glowing(at, bore.unit, near(at.x + track.across(met) - track.engine.x, bore)) }
            bore.lights.forEach { at -> light?.let { picture(it, at, bore.unit * 0.55f) } }
        },
    )
}

@Composable
internal fun TunnelBefore(on: OnTrack, nth: Int) {
    val track = on.track
    val met = track.driving.ride.meets[nth]
    Spacer(
        Modifier.fillMaxSize().passing { track.across(met) }.drawBehind {
            val bore = Bore(track)
            drawRoundRect(KidsTunnel, bore.at, bore.size, bore.round, alpha = 0.32f)
        },
    )
}

private fun near(away: Float, bore: Bore): Float = (1f - abs(away) / (bore.long * 0.3f)).coerceIn(0f, 1f)

private fun DrawScope.glowing(at: Offset, unit: Float, near: Float) {
    val middle = at - Offset(0f, unit * 0.27f)
    val round = unit * (0.7f + 0.5f * near)
    val shades = listOf(KidsLamp[0].copy(alpha = 0.45f + 0.45f * near), KidsLamp[1].copy(alpha = 0f))
    drawCircle(Brush.radialGradient(shades, middle, round), round, middle)
}

private fun hillOver(bore: Bore, size: Size) = Path().apply {
    val left = -bore.long
    val top = bore.at.y - bore.unit * 0.55f
    val out = bore.unit * 1.5f
    moveTo(left - out, size.height)
    cubicTo(left - out * 0.6f, bore.at.y, left - out * 0.2f, top, left * 0.8f, top)
    cubicTo(left * 0.6f, top - bore.unit * 0.25f, left * 0.4f, top - bore.unit * 0.25f, left * 0.2f, top)
    cubicTo(out * 0.2f, top, out * 0.6f, bore.at.y, out, size.height)
    close()
}
