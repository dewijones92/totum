@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.theme.KidsDusk
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMapSand
import com.dewijones92.totum.theme.KidsNightSky
import com.dewijones92.totum.theme.KidsRainCloud
import com.dewijones92.totum.theme.KidsSnow
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsToy
import kotlin.math.abs
import kotlin.math.sin

@Composable
internal fun Ground(map: MapPlan.MapOn, night: Boolean, voyage: Voyage, clock: FloatState) {
    val here = map.chapter.look.land
    val air = airOfTheRide(here.night)
    val land = remember(map, air) { landOf(here.place, air) }
    val colours = remember(map, air) { if (here.night) here.colours else here.colours.under(air.weather) }
    val grows = here.grows?.let { rememberPicture(it) }
    val landmark = rememberPicture(here.landmark)
    val afloat = here.afloat.map { rememberPicture(it) }
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val unit = map.unit
            drawRect(colours.ground)
            drawRect(Brush.verticalGradient(land.sky, endY = map.horizon), size = Size(size.width, map.horizon))
            hills(map, land.far)
            drawPath(map.sea, colours.shore, style = Stroke(52f * unit))
            drawPath(map.sea, colours.water)
            drawPath(map.island, colours.shore, style = Stroke(40f * unit))
            drawPath(map.island, colours.island)
            map.peaks.zip(here.peaks).forEachIndexed { nth, (foot, shades) ->
                peak(foot, (150f + 20f * nth) * unit, (150f + 25f * nth) * unit, shades)
            }
            map.trees.forEach { foot ->
                if (grows == null) tree(foot, 105f * unit, land.leaf, land.snow) else picture(grows, foot, 80f * unit)
            }
            map.afloat.zip(afloat).forEach { (foot, drawn) -> drawn?.let { picture(it, foot, 110f * unit) } }
            landmark?.let { picture(it, map.landmark, 190f * unit) }
            drawPath(map.track, land.track, style = Stroke(30f * unit, cap = StrokeCap.Round))
            val sleepers = PathEffect.dashPathEffect(floatArrayOf(7f * unit, 13f * unit))
            drawPath(map.track, KidsMapSand, style = Stroke(16f * unit, pathEffect = sleepers))
            val dots = PathEffect.dashPathEffect(floatArrayOf(4f * unit, 24f * unit))
            val flown = Stroke(10f * unit, cap = StrokeCap.Round, pathEffect = dots)
            map.flight?.let { drawPath(it, KidsLight, style = flown) }
            if (night) drawRect(KidsNightSky.first(), alpha = 0.5f)
        },
    )
    val star = remember { starPath() }
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().testTag(KIDS_RAINBOW_TAG).drawBehind {
            rainbow(map.rainbow, voyage.rainbow, clock.floatValue)
            starsOn(map.rainbow, voyage.starred, star)
        },
    )
}

private fun MapColours.under(weather: Weather): MapColours = when (weather) {
    Weather.SNOW -> toward(KidsSnow, land = 0.72f, sea = 0.3f)
    Weather.EVENING -> toward(KidsDusk, land = 0.3f, sea = 0.3f)
    Weather.RAIN -> toward(KidsRainCloud, land = 0.18f, sea = 0.3f)
    Weather.SUN -> this
}

private fun MapColours.toward(other: Color, land: Float, sea: Float) =
    MapColours(lerp(ground, other, land), lerp(water, other, sea), lerp(shore, other, land), lerp(island, other, land))

private fun DrawScope.hills(map: MapPlan.MapOn, far: List<Color>) = repeat(HILLS_FAR) { nth ->
    val wide = size.width * 0.34f
    val high = (34f + 16f * (nth % 2)) * map.unit
    val left = size.width * (nth * 0.25f - 0.14f)
    drawOval(far[nth % far.size], Offset(left, map.horizon - high * 0.55f), Size(wide, high))
}

@Composable
internal fun TheWayOn(map: MapPlan.MapOn, travels: Travels, clock: FloatState) {
    val next = travels.voyage.train.takeIf { it.chapter == map.chapter } ?: return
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
