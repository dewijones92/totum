@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSpoke
import com.dewijones92.totum.theme.KidsSteel
import com.dewijones92.totum.theme.KidsWagons
import com.dewijones92.totum.theme.KidsWheel
import kotlinx.coroutines.delay
import kotlin.math.sin

@Composable
internal fun Train(
    wagons: Int,
    aboard: List<String>,
    track: Color,
    clock: FloatState,
    modifier: Modifier = Modifier,
    tallest: Dp = TALLEST,
    leaving: Boolean = false,
    onGone: () -> Unit = {},
) {
    val away = remember { Animatable(0f) }
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(leaving) {
        if (leaving) {
            delay(STANDS_MS)
            away.animateTo(1f, tween(ROLLS_MS, easing = FastOutLinearInEasing))
            gone()
        }
    }
    val engine = rememberPicture("🚂")
    val loads = List(wagons) { wagon -> rememberLoad(aboard.getOrNull(wagon)) }
    BoxWithConstraints(modifier.fillMaxWidth().testTag(KIDS_TRAIN_TAG), contentAlignment = Alignment.BottomStart) {
        val long = minOf(maxWidth * 0.94f / (wagons + ENGINE_LENGTH), tallest / TALL)
        Spacer(Modifier.fillMaxWidth().height(long * TALL).drawBehind { rails(long.toPx(), track) })
        Spacer(
            Modifier
                .matchParentSize()
                .graphicsLayer { translationX = -away.value * size.width * 1.4f }
                .drawBehind {
                    val unit = long.toPx()
                    val rolled = away.value * size.width * 1.4f
                    val start = (size.width - unit * (wagons + ENGINE_LENGTH)) / 2
                    smoke(unit, start, clock.floatValue)
                    loads.forEachIndexed { nth, load ->
                        val at = Offset(start + unit * (ENGINE_LENGTH + nth), rail(unit))
                        val foot = at + Offset(unit * 0.44f, -unit * (0.22f + (1f - load.settled.value)))
                        load.picture?.let { picture(it, foot, unit * 0.72f) }
                        wagon(at, unit, KidsWagons[nth % KidsWagons.size], rolled)
                    }
                    val hum = sin(clock.floatValue * 5f) * unit * 0.01f
                    val foot = Offset(start + unit * 0.66f, rail(unit) + unit * 0.08f + hum)
                    engine?.let { picture(it, foot, unit * 1.3f) }
                },
        )
    }
}

private class Load(val picture: ImageBitmap?, val settled: State<Float>)

@Composable
private fun rememberLoad(drawn: String?): Load {
    val picture = drawn?.let { rememberPicture(it) }
    val settled = animateFloatAsState(
        targetValue = if (drawn == null) 0f else 1f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow),
        label = "hops aboard",
    )
    return remember(picture, settled) { Load(picture, settled) }
}

private fun DrawScope.rail(unit: Float) = size.height - unit * 0.14f

private fun DrawScope.rails(unit: Float, track: Color) {
    val top = rail(unit)
    drawRect(track, Offset(0f, top), Size(size.width, unit * 0.05f))
    var x = 0f
    while (x < size.width) {
        drawRect(track, Offset(x, top + unit * 0.05f), Size(unit * 0.12f, unit * 0.08f))
        x += unit * 0.24f
    }
}

private fun DrawScope.smoke(unit: Float, start: Float, seconds: Float) = repeat(PUFFS) { nth ->
    val risen = (seconds * 0.45f + nth / PUFFS.toFloat()) % 1f
    val at = Offset(start + unit * (0.42f + risen * 0.7f), rail(unit) - unit * (1.08f + risen * 0.5f))
    drawCircle(KidsLight, unit * (0.08f + risen * 0.17f), at, alpha = (1f - risen) * 0.8f)
}

private fun DrawScope.wagon(at: Offset, unit: Float, colours: List<Color>, rolled: Float) {
    drawRect(KidsWheel, at + Offset(-unit * 0.12f, -unit * 0.24f), Size(unit * 0.16f, unit * 0.05f))
    val top = at.y - unit * 0.48f
    drawRoundRect(
        brush = Brush.verticalGradient(colours, startY = top, endY = top + unit * 0.36f),
        topLeft = Offset(at.x, top),
        size = Size(unit * 0.88f, unit * 0.36f),
        cornerRadius = CornerRadius(unit * 0.1f),
    )
    drawRoundRect(
        color = KidsLight,
        topLeft = Offset(at.x + unit * 0.06f, top + unit * 0.04f),
        size = Size(unit * 0.76f, unit * 0.055f),
        cornerRadius = CornerRadius(unit * 0.03f),
        alpha = 0.45f,
    )
    listOf(0.22f, 0.66f).forEach { x -> wheel(at + Offset(unit * x, -unit * 0.1f), unit * 0.115f, rolled) }
}

private fun DrawScope.wheel(middle: Offset, radius: Float, rolled: Float) {
    drawCircle(KidsWheel, radius, middle)
    val shine = Brush.verticalGradient(KidsSteel, startY = middle.y - radius, endY = middle.y + radius)
    drawCircle(shine, radius * 0.68f, middle)
    repeat(3) { spoke ->
        rotate(spoke * 60f - Math.toDegrees((rolled / radius).toDouble()).toFloat(), middle) {
            val reach = Offset(radius * 0.6f, 0f)
            drawLine(KidsSpoke, middle - reach, middle + reach, strokeWidth = radius * 0.14f)
        }
    }
    drawCircle(KidsSpoke, radius * 0.2f, middle)
}

internal const val KIDS_TRAIN_TAG = "kids-train"
internal val TALLEST = 150.dp
private const val TALL = 1.7f
private const val ENGINE_LENGTH = 1.38f
private const val PUFFS = 5
private const val STANDS_MS = 2_000L
private const val ROLLS_MS = 2_800
