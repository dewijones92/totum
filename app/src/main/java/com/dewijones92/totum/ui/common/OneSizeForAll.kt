package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em

/**
 * [style] with its letters as large as asked for, or as large as still lets the widest of [names] stand whole on one
 * line of [room]. All of them get the same size.
 */
@Composable
internal fun rememberOneSizeForAll(names: List<String>, style: TextStyle, room: Dp): TextStyle {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(names, style, room, density) {
        val most = with(density) { room.toPx() }
        fun widest(tried: TextStyle) =
            names.maxOf { measurer.measure(it, tried, softWrap = false, maxLines = 1, density = density).size.width }

        var fitting = style
        var letters = with(density) { style.fontSize.toPx() }
        var width = widest(fitting)
        while (width > most && letters > 1f) {
            letters *= minOf(most / width, A_LITTLE_SMALLER)
            fitting = style.withLetters(letters, density)
            width = widest(fitting)
        }
        fitting
    }
}

private fun TextStyle.withLetters(px: Float, density: Density) = copy(
    fontSize = with(density) { px.toSp() },
    letterSpacing = (letterSpacing.value / fontSize.value).em,
    lineHeight = (lineHeight.value / fontSize.value).em,
)

/** Material's own tooltip: a long press on [content] shows [name] in the letters the person asked for. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LargeOnALongPress(name: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = { PlainTooltip { Text(name) } },
            state = rememberTooltipState(),
            content = content,
        )
    }
}

private const val A_LITTLE_SMALLER = 0.99f
