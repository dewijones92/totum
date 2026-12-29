@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.theme.KidsMeadowPetals
import com.dewijones92.totum.theme.KidsSun
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

private class Bloom(val at: Offset, val petal: Color) {
    val grown = Animatable(0f)
}

@Composable
internal fun Blooms(petals: List<Color>, modifier: Modifier = Modifier) {
    val blooms = remember { mutableStateListOf<Bloom>() }
    val scope = rememberCoroutineScope()
    Spacer(
        modifier.fillMaxSize()
            .pointerInput(petals) {
                detectTapGestures { at ->
                    if (blooms.size >= MOST) return@detectTapGestures
                    val bloom = Bloom(at, petals[blooms.size % petals.size])
                    blooms += bloom
                    scope.launch {
                        bloom.grown.animateTo(1f, tween(BLOOMS_MS, easing = LinearEasing))
                        blooms -= bloom
                    }
                }
            }
            .drawBehind {
                blooms.forEach { bloom ->
                    val grown = bloom.grown.value
                    val open = sin(PI.toFloat() * minOf(grown * 1.6f, 1f - grown * 0.5f)).coerceAtLeast(0f)
                    val tall = 34.dp.toPx() * open
                    if (tall > 0f) flower(bloom.at, tall, bloom.petal, sway = sin(grown * 14f) * 12f)
                }
            },
    )
}

@Composable
internal fun Petals(modifier: Modifier = Modifier) {
    val fallen = remember { Animatable(0f) }
    LaunchedEffect(Unit) { fallen.animateTo(1f, tween(FALLS_MS, easing = LinearEasing)) }
    val colours = remember { KidsMeadowPetals + KidsSun }
    Spacer(
        modifier.fillMaxSize().drawBehind {
            val at = fallen.value
            if (at >= 1f) return@drawBehind
            repeat(PETALS) { nth ->
                val x = (nth * 61 % 100) / 100f + sin(at * 9f + nth) * 0.03f
                val y = at * (1.3f + nth % 5 * 0.12f) - 0.1f - nth % 7 * 0.05f
                val side = size.minDimension * (0.009f + 0.004f * (nth % 3))
                val alpha = (1f - at) * 0.9f
                drawCircle(colours[nth % colours.size], side, Offset(x * size.width, y * size.height), alpha)
            }
        },
    )
}

private const val MOST = 12
private const val BLOOMS_MS = 1_800
private const val PETALS = 42
private const val FALLS_MS = 4_800
