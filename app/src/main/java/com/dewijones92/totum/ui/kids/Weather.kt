@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import com.dewijones92.totum.theme.KidsDrop
import com.dewijones92.totum.theme.KidsSnow
import com.dewijones92.totum.ui.common.rememberAnimatorScale
import kotlin.math.sin

internal enum class Weather(val falls: Boolean = false) { SUN, RAIN(falls = true), SNOW(falls = true), EVENING }

internal data class Air(
    val night: Boolean,
    val weather: Weather = Weather.SUN,
    val firstToPass: Int? = null,
    val falls: Boolean = true,
)

internal val LocalRideWeather = compositionLocalOf { Weather.SUN }

internal fun weatherOf(ride: Int): Weather = RIDES[ride.mod(RIDES.size)]

@Composable
internal fun airOfTheRide(night: Boolean): Air = Air(night, LocalRideWeather.current, falls = false)

@Composable
internal fun Falling(air: Air, clock: FloatState) {
    if (!air.weather.falls || rememberAnimatorScale() == 0f) return
    AnimatedVisibility(
        visible = air.falls,
        enter = EnterTransition.None,
        exit = fadeOut(tween(STOPS_MS)),
        label = "it stops falling",
    ) {
        Spacer(
            Modifier.fillMaxSize().graphicsLayer().drawBehind {
                if (air.weather == Weather.RAIN) rain(clock.floatValue) else snow(clock.floatValue)
            },
        )
    }
}

private fun DrawScope.rain(seconds: Float) = repeat(DROPS) { nth ->
    val fallen = (seconds * (0.26f + 0.02f * (nth % 4)) + nth * 0.171f) % 1f
    val from = Offset((nth * 61 % 97) / 97f * size.width, fallen * size.height * 1.1f - size.height * 0.05f)
    val long = size.height * 0.02f
    drawLine(KidsDrop, from, from + Offset(-long * 0.16f, long), unitOf(size) * 0.007f, StrokeCap.Round, alpha = 0.55f)
}

private fun DrawScope.snow(seconds: Float) = repeat(FLAKES) { nth ->
    val fallen = (seconds * (0.05f + 0.01f * (nth % 4)) + nth * 0.137f) % 1f
    val x = (nth * 53 % 101) / 101f + sin(seconds * 0.7f + nth) * 0.02f
    val at = Offset(x * size.width, fallen * size.height * 1.1f - size.height * 0.05f)
    drawCircle(KidsSnow, unitOf(size) * (0.006f + 0.003f * (nth % 3)), at, alpha = 0.9f)
}

private val RIDES = listOf(Weather.SUN, Weather.SNOW, Weather.EVENING, Weather.RAIN)
private const val DROPS = 34
private const val FLAKES = 40
private const val STOPS_MS = 2_000
