@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.PI
import kotlin.math.sin

internal data class Passing(val drawn: String, val going: Float)

internal fun whoPasses(place: Place): List<String> = when (place) {
    Place.MEADOW -> listOf("🦋", "✈️", "🚁")
    Place.VALLEY -> listOf("🐉", "🚁", "🦋")
    Place.SEASIDE -> listOf("🐳", "✈️", "🚁")
}

internal fun passing(place: Place, first: Int, seconds: Float): Passing? {
    val since = seconds % EVERY_S - RESTS_S
    if (since < 0f) return null
    val who = whoPasses(place)
    return Passing(who[(first + (seconds / EVERY_S).toInt()) % who.size], since / (EVERY_S - RESTS_S))
}

@Composable
internal fun Passers(place: Place, first: Int, clock: FloatState) {
    val pictures = whoPasses(place).associateWith { key(it) { rememberPicture(it) } }
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val now = passing(place, first, clock.floatValue) ?: return@drawBehind
            val picture = pictures[now.drawn] ?: return@drawBehind
            when (now.drawn) {
                "🐳" -> surfaces(picture, now.going)
                "✈️" -> flies(picture, across = now.going, tilt = 45f, now.going)
                else -> flies(picture, across = 1f - now.going, tilt = sin(now.going * 12f) * 5f, now.going)
            }
        },
    )
}

private fun DrawScope.flies(picture: ImageBitmap, across: Float, tilt: Float, going: Float) {
    val side = unitOf(size) * 0.17f
    val foot = Offset((across * 1.4f - 0.2f) * size.width, size.height * (LOWEST_SKY + sin(going * 10f) * 0.012f))
    rotate(tilt, foot - Offset(0f, side / 2)) { picture(picture, foot, side) }
}

private fun DrawScope.surfaces(picture: ImageBitmap, going: Float) {
    val up = sin(going * PI.toFloat())
    picture(picture, Offset(size.width * 0.2f, size.height * (0.68f - 0.12f * up)), unitOf(size) * 0.24f)
}

private const val LOWEST_SKY = 0.21f
private const val EVERY_S = 24f
private const val RESTS_S = 14f
