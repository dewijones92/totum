package com.dewijones92.totum.ui.cast

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The buttons stand beside the sentence only where it stays readable there. On a narrow phone, with large letters or
 * with a long sentence they go below it. Each of the two is one element.
 */
@Composable
internal fun SentenceBesideButtons(
    sentence: @Composable () -> Unit,
    buttons: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(contents = listOf(sentence, buttons), modifier = modifier.fillMaxWidth()) { (told, offered), room ->
        val loose = room.copy(minWidth = 0, minHeight = 0)
        val row = offered.first().measure(loose)
        val left = room.maxWidth - row.width - GAP.roundToPx()
        val inOneLine = told.first().maxIntrinsicWidth(Constraints.Infinity)
        val beside = left >= NARROWEST.roundToPx() && inOneLine <= left * LINES_BESIDE
        val width = if (beside) left else room.maxWidth
        val words = told.first().measure(loose.copy(minWidth = width, maxWidth = width))
        val height = if (beside) maxOf(words.height, row.height) else words.height + row.height
        layout(room.maxWidth, height) {
            val centre = Alignment.CenterVertically
            words.placeRelative(0, if (beside) centre.align(words.height, height) else 0)
            row.placeRelative(
                room.maxWidth - row.width,
                if (beside) centre.align(row.height, height) else words.height,
            )
        }
    }
}

private val GAP = 8.dp
private val NARROWEST = 160.sp

/** A little under two lines, for words do not fill a line to its end. */
private const val LINES_BESIDE = 1.8f
