@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSponge
import com.dewijones92.totum.theme.KidsTrunk
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun Sponge(board: Board, at: () -> Offset) {
    val side = maxOf(board.share(0.3f), 84.dp)
    Spacer(
        Modifier
            .offset {
                val corner = at() - Offset(side.toPx(), side.toPx()) / 2f
                IntOffset(corner.x.roundToInt(), corner.y.roundToInt())
            }
            .size(side)
            .testTag(KIDS_SPONGE_TAG)
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                rotationZ = sin(at().x / size.width * 5f) * 9f
            }
            .drawBehind { soapySponge() },
    )
}

private fun DrawScope.soapySponge() {
    val side = size.minDimension
    val body = Size(side * 0.84f, side * 0.46f)
    val corner = Offset(side * 0.08f, side * 0.34f)
    val round = CornerRadius(side * 0.13f)
    drawRoundRect(Brush.verticalGradient(KidsSponge, corner.y, corner.y + body.height), corner, body, round)
    HOLES.forEach { (x, y, wide) ->
        drawCircle(KidsTrunk, side * wide, Offset(side * x, side * y), alpha = 0.35f)
    }
    drawRoundRect(KidsTrunk, corner, body, round, style = Stroke(side * 0.02f))
    SUDS.forEach { (x, y, wide) ->
        val middle = Offset(side * x, side * y)
        drawCircle(KidsLight, side * wide, middle)
        drawCircle(KidsTrunk, side * wide, middle, alpha = 0.3f, style = Stroke(side * 0.012f))
    }
}

private val HOLES = listOf(
    Triple(0.24f, 0.56f, 0.035f),
    Triple(0.42f, 0.66f, 0.045f),
    Triple(0.6f, 0.57f, 0.03f),
    Triple(0.77f, 0.67f, 0.04f),
    Triple(0.3f, 0.72f, 0.025f),
)
private val SUDS = listOf(
    Triple(0.16f, 0.36f, 0.09f),
    Triple(0.34f, 0.29f, 0.12f),
    Triple(0.55f, 0.32f, 0.1f),
    Triple(0.74f, 0.28f, 0.13f),
    Triple(0.88f, 0.4f, 0.07f),
    Triple(0.46f, 0.16f, 0.05f),
    Triple(0.63f, 0.13f, 0.035f),
)
internal const val KIDS_SPONGE_TAG = "kids-sponge"
