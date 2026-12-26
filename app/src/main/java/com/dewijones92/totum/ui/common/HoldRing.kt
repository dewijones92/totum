package com.dewijones92.totum.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/** How a hold on an icon over the picture looks: the ring that fills, and the words that count down. */
internal fun Modifier.holdRing(hold: HoldState, color: Color): Modifier = drawBehind {
    if (hold.counting) {
        val width = RING_WIDTH.toPx()
        drawArc(
            color = color,
            startAngle = RING_TOP,
            sweepAngle = RING_WHOLE * hold.fraction,
            useCenter = false,
            topLeft = Offset(width / 2, width / 2),
            size = Size(size.width - width, size.height - width),
            style = Stroke(width),
        )
    }
}

internal fun holdSecondsLeft(fraction: Float, holdMs: Int): Int =
    ceil((1f - fraction) * holdMs / MS_PER_SECOND).toInt().coerceAtLeast(1)

@Composable
internal fun HoldWords(words: String, style: TextStyle, modifier: Modifier = Modifier) {
    Text(
        text = words,
        color = Color.White,
        style = style,
        textAlign = TextAlign.Center,
        modifier = modifier
            .background(Color.Black.copy(alpha = BACKING_ALPHA), RoundedCornerShape(CORNER))
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    )
}

private const val MS_PER_SECOND = 1_000f
private const val BACKING_ALPHA = 0.8f
private const val RING_TOP = -90f
private const val RING_WHOLE = 360f
private val RING_WIDTH = 4.dp
private val CORNER = 16.dp
