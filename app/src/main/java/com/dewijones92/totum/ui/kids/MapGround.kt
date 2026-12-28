@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMapGrass
import com.dewijones92.totum.theme.KidsMapIsland
import com.dewijones92.totum.theme.KidsMapSand
import com.dewijones92.totum.theme.KidsMapSea
import com.dewijones92.totum.theme.KidsMeadowFar
import com.dewijones92.totum.theme.KidsMeadowLeaf
import com.dewijones92.totum.theme.KidsMeadowSky
import com.dewijones92.totum.theme.KidsMeadowTrack
import com.dewijones92.totum.theme.KidsMountain
import com.dewijones92.totum.theme.KidsMountainFar
import com.dewijones92.totum.theme.KidsNightSky
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsToy
import kotlin.math.abs
import kotlin.math.sin

@Composable
internal fun Ground(map: MapPlan.MapOn, night: Boolean, colours: List<Float>, clock: FloatState) {
    val castle = rememberPicture("castle")
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val unit = map.unit
            drawRect(KidsMapGrass)
            drawRect(Brush.verticalGradient(KidsMeadowSky, endY = map.horizon), size = Size(size.width, map.horizon))
            hills(map)
            drawPath(map.sea, KidsMapSand, style = Stroke(52f * unit))
            drawPath(map.sea, KidsMapSea)
            drawPath(map.island, KidsMapSand, style = Stroke(40f * unit))
            drawPath(map.island, KidsMapIsland)
            map.peaks.forEachIndexed { nth, foot ->
                val colours = if (nth == map.peaks.lastIndex) KidsMountain else KidsMountainFar
                peak(foot, (150f + 20f * nth) * unit, (150f + 25f * nth) * unit, colours)
            }
            map.trees.forEach { tree(it, 105f * unit, KidsMeadowLeaf) }
            castle?.let { picture(it, map.castle, 190f * unit) }
            drawPath(map.track, KidsMeadowTrack, style = Stroke(30f * unit, cap = StrokeCap.Round))
            val sleepers = PathEffect.dashPathEffect(floatArrayOf(7f * unit, 13f * unit))
            drawPath(map.track, KidsMapSand, style = Stroke(16f * unit, pathEffect = sleepers))
            val dots = PathEffect.dashPathEffect(floatArrayOf(4f * unit, 24f * unit))
            drawPath(map.flight, KidsLight, style = Stroke(10f * unit, cap = StrokeCap.Round, pathEffect = dots))
            if (night) drawRect(KidsNightSky.first(), alpha = 0.5f)
        },
    )
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().testTag(KIDS_RAINBOW_TAG).drawBehind {
            rainbow(map.rainbow, colours, clock.floatValue)
        },
    )
}

private fun DrawScope.hills(map: MapPlan.MapOn) = repeat(HILLS_FAR) { nth ->
    val wide = size.width * 0.34f
    val high = (34f + 16f * (nth % 2)) * map.unit
    val left = size.width * (nth * 0.25f - 0.14f)
    drawOval(KidsMeadowFar[nth % 2], Offset(left, map.horizon - high * 0.55f), Size(wide, high))
}

@Composable
internal fun TheWayOn(map: MapPlan.MapOn, travels: Travels, clock: FloatState) {
    val next = travels.voyage.train
    val from = map.parked(travels.at)
    val to = map.parked(next)
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val seconds = clock.floatValue
            val step = 26f * map.unit
            if (abs(to - from) > A_LITTLE_WAY) {
                repeat(LIGHTS) { nth ->
                    val along = (nth + seconds * 0.8f % 1f) / LIGHTS
                    val at = map.engine(from + (to - from) * (0.12f + 0.88f * along))
                    drawCircle(KidsLight, step * 0.42f, at, alpha = 0.95f)
                    drawCircle(KidsSun, step * 0.3f, at)
                }
            }
            val tip = map.middle(next) - Offset(0f, map.round * 1.1f + step * (0.5f + 0.35f * sin(seconds * 4f)))
            arrowDown(tip, step * 1.9f)
        },
    )
}

private fun DrawScope.arrowDown(tip: Offset, side: Float) {
    val arrow = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(tip.x - side * 0.5f, tip.y - side * 0.52f)
        lineTo(tip.x - side * 0.2f, tip.y - side * 0.52f)
        lineTo(tip.x - side * 0.2f, tip.y - side)
        lineTo(tip.x + side * 0.2f, tip.y - side)
        lineTo(tip.x + side * 0.2f, tip.y - side * 0.52f)
        lineTo(tip.x + side * 0.5f, tip.y - side * 0.52f)
        close()
    }
    drawPath(arrow, KidsLight, style = Stroke(side * 0.22f, join = StrokeJoin.Round))
    drawPath(arrow, KidsToy)
}

internal const val KIDS_RAINBOW_TAG = "kids-rainbow"
private const val A_LITTLE_WAY = 0.02f
private const val LIGHTS = 7
private const val HILLS_FAR = 5
