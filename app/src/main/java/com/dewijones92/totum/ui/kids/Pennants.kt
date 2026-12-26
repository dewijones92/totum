package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.theme.KidsPennants

@Composable
internal fun Pennants(flying: Int, of: Int, empty: Color, modifier: Modifier = Modifier, high: Dp = 20.dp) =
    Canvas(modifier.size(high * of, high)) {
        repeat(of) { nth ->
            val shape = pennant(left = size.height * (nth + INSET), side = size.height * (1f - 2 * INSET))
            if (nth < flying) {
                drawPath(shape, KidsPennants[nth % KidsPennants.size])
            } else {
                drawPath(shape, empty, style = Stroke(LINE.toPx(), join = StrokeJoin.Round))
            }
        }
    }

internal fun pennant(left: Float, side: Float) = Path().apply {
    moveTo(left, side * INSET)
    lineTo(left + side, side * INSET)
    lineTo(left + side / 2, side * (1f + INSET))
    close()
}

private const val INSET = 0.08f
private val LINE = 1.5.dp
