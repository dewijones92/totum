@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import com.dewijones92.totum.theme.KidsMeadowPetals
import com.dewijones92.totum.theme.KidsSun
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal class Lively(private val scope: CoroutineScope) {
    private val moved = Animatable(1f)
    val star = starPath()
    val at: Float get() = moved.value

    fun touch() {
        scope.launch {
            moved.snapTo(0f)
            moved.animateTo(1f, tween(MOVES_MS, easing = LinearEasing))
        }
    }

    private companion object {
        const val MOVES_MS = 1_100
    }
}

@Composable
internal fun rememberLively(): Lively {
    val scope = rememberCoroutineScope()
    return remember { Lively(scope) }
}

internal fun Modifier.posed(pose: () -> Pose): Modifier = graphicsLayer {
    val now = pose()
    translationX = now.x * size.width
    translationY = now.y * size.height
    rotationZ = now.tilt
    scaleX = now.wide
    scaleY = now.tall
    transformOrigin = TransformOrigin(0.5f, 1f)
}

internal fun Modifier.sparkling(lively: Lively): Modifier = drawBehind {
    val at = lively.at
    if (at >= 1f) return@drawBehind
    val side = size.minDimension
    val out = 1f - (1f - at) * (1f - at)
    repeat(SPARKS) { nth ->
        val angle = nth * 2f * PI.toFloat() / SPARKS + at * 0.5f
        val reach = side * (0.46f + out * (0.12f + 0.06f * (nth % 3)))
        val spot = center + Offset(cos(angle) * reach, sin(angle) * reach)
        val colour = SPARK_COLOURS[nth % SPARK_COLOURS.size]
        placed(lively.star, spot, side * (0.035f + 0.015f * (nth % 3)) * (1f - at * at), colour)
    }
}

private val SPARK_COLOURS = listOf(KidsSun) + KidsMeadowPetals
private const val SPARKS = 16
