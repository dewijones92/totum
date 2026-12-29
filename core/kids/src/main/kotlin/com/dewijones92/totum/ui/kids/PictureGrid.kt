@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min

internal fun gridFor(count: Int, width: Float, height: Float, gap: Float): GridShape =
    (1..count.coerceAtLeast(1)).map { columns ->
        val rows = (count + columns - 1) / columns
        GridShape(columns, minOf((width - gap * (columns - 1)) / columns, (height - gap * (rows - 1)) / rows))
    }.maxBy(GridShape::side)

internal data class GridShape(val columns: Int, val side: Float)

@Composable
internal fun PictureGrid(count: Int, modifier: Modifier = Modifier, card: @Composable (Int, DpSize) -> Unit) =
    Grid(count, tallest = 1f, modifier, widest = 1.25f, card)

@Composable
internal fun Grid(
    count: Int,
    tallest: Float,
    modifier: Modifier = Modifier,
    widest: Float = 1f,
    card: @Composable (Int, DpSize) -> Unit,
) = BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    val shape = gridFor(count, maxWidth.value, maxHeight.value, CARD_GAP.value)
    val rows = (count + shape.columns - 1) / shape.columns
    val share = (maxWidth - CARD_GAP * (shape.columns - 1)) / shape.columns
    val wide = if (tallest > 1f) share else shape.side.dp
    val side = wide.coerceIn(0.dp, LARGEST_CARD * tallest)
    val size = DpSize(
        width = max(side, min(side * widest, share)),
        height = min(side * tallest, (maxHeight - CARD_GAP * (rows - 1)) / rows),
    )
    Column(verticalArrangement = Arrangement.spacedBy(CARD_GAP), horizontalAlignment = Alignment.CenterHorizontally) {
        for (row in (0 until count).chunked(shape.columns)) {
            Row(horizontalArrangement = Arrangement.spacedBy(CARD_GAP)) { row.forEach { card(it, size) } }
        }
    }
}

internal val CARD_GAP = 16.dp
internal val LARGEST_CARD = 340.dp
