package com.dewijones92.totum.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** Where one row of a list was laid out. */
internal data class RowSpan(val key: Any, val offset: Int, val size: Int) {
    val end: Int get() = offset + size
}

internal fun LazyListState.spansOnScreen(): List<RowSpan> =
    layoutInfo.visibleItemsInfo.map { RowSpan(it.key, it.offset, it.size) }

/** How far down from the top a heading that stays there hides the rows under it (ADR 325). */
internal fun coveredAtTheTop(rows: List<RowSpan>): Int {
    val (top, next) = rows.take(2).takeIf { it.size == 2 } ?: return 0
    return if (top.end > next.offset) top.end.coerceAtLeast(0) else 0
}

/** A heading that stays at the top may take a quarter of the list. A taller one is shown in its short form there. */
internal fun fillsThePage(headingPx: Int, listPx: Int): Boolean = headingPx * QUARTERS > listPx

/**
 * The heading of a group, which stays at the top of the list while the rows of the group go by under it (ADR 325).
 *
 * It has the page's own colour behind its round corners, no touch goes through to a row nobody can see, and [content]
 * is told when it has to be short: when it would fill the page, or always when [alwaysShort]. The list goes on
 * counting with its whole height, so nothing jumps when it is whole again.
 */
@Composable
internal fun HeldAtTheTop(
    place: ListPlace,
    key: Any,
    held: Boolean,
    lifted: Boolean = false,
    alwaysShort: Boolean = false,
    content: @Composable (short: Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val measured = remember(key, density, configuration) { Triple(key, density, configuration) }
    val tooTall by remember(place, measured) {
        derivedStateOf {
            fillsThePage(place.wholeHeights[measured] ?: 0, place.list.layoutInfo.viewportSize.height)
        }
    }
    val short = held && (alwaysShort || tooTall)
    val whole = with(density) { (place.wholeHeights[measured] ?: 0).toDp() }
    val behind = if (lifted) Modifier else Modifier.background(MaterialTheme.colorScheme.background)
    Box(Modifier.heightIn(min = if (short) whole else 0.dp)) {
        Box(behind.pointerInput(Unit) {}.onSizeChanged { if (!short) place.wholeHeights[measured] = it.height }) {
            content(short)
        }
    }
}

private const val QUARTERS = 4
