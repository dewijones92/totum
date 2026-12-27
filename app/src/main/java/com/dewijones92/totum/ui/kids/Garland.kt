@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsPennants
import com.dewijones92.totum.theme.KidsTrunk
import kotlinx.coroutines.delay

@Composable
internal fun Garland(game: Game, flying: Int, newest: Boolean, side: Dp) {
    if (flying == 0) return
    val grown = remember(flying) { Animatable(if (newest) 0f else 1f) }
    LaunchedEffect(grown) {
        if (grown.value == 1f) return@LaunchedEffect
        delay(SEEN_FIRST_MS)
        grown.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow))
    }
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(side * GARLAND_HIGH)
            .testTag("$KIDS_GARLAND_TAG${game.name.lowercase()}")
            .drawBehind {
                drawPath(rope(), KidsTrunk, style = Stroke(size.height * 0.07f))
                val slots = maxOf(MOST_PENNANTS, flying)
                repeat(flying) { nth ->
                    hung(nth, slots, KidsPennants[nth % KidsPennants.size], if (nth == flying - 1) grown.value else 1f)
                }
            },
    )
}

private fun DrawScope.rope() = Path().apply {
    moveTo(0f, size.height * HANGS_AT)
    quadraticTo(center.x, size.height * (HANGS_AT + 2 * SAGS), size.width, size.height * HANGS_AT)
}

private fun DrawScope.hung(nth: Int, slots: Int, colour: Color, grown: Float) {
    val slot = size.width * (1f - 2 * BESIDE) / slots
    val side = minOf(slot * 0.9f, size.height * 0.55f)
    val middle = size.width * BESIDE + slot * (nth + 0.5f)
    val along = middle / size.width
    val top = size.height * (HANGS_AT + 4 * SAGS * along * (1f - along))
    withTransform({
        translate(middle - side / 2, top)
        scale(grown, grown, Offset(side / 2, 0f))
    }) {
        val shape = pennant(left = 0f, side = side)
        drawPath(shape, colour)
        drawPath(shape, KidsLight, alpha = 0.8f, style = Stroke(side * 0.07f))
    }
}

internal const val KIDS_GARLAND_TAG = "kids-garland-"
internal const val MOST_PENNANTS = 9
private const val GARLAND_HIGH = 0.17f
private const val HANGS_AT = 0.22f
private const val SAGS = 0.08f
private const val BESIDE = 0.09f
private const val SEEN_FIRST_MS = 400L
