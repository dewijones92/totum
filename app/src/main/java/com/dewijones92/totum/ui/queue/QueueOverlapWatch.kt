package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private const val SETTLE_MS = 800L
private const val TOLERANCE_PX = 1
private const val LISTED = 3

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

/** Rows laid out over one another by mistake. The heading that stays at the top lies over the next row on purpose. */
internal fun overlapsIn(rows: List<RowSpan>, isHeading: (Any) -> Boolean): List<Pair<RowSpan, RowSpan>> {
    val scrolling = if (rows.firstOrNull()?.let { isHeading(it.key) } == true) rows.drop(1) else rows
    return scrolling.zipWithNext().filter { (a, b) -> a.end > b.offset + TOLERANCE_PX }
}

@Composable
internal fun WatchForOverlappingRows(listState: LazyListState, isHeading: (Any) -> Boolean) {
    val heading by rememberUpdatedState(isHeading)
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.firstVisibleItemIndex }
            .collectLatest { (scrolling, first) ->
                if (scrolling) return@collectLatest
                delay(SETTLE_MS)
                val overlaps = overlapsIn(listState.spansOnScreen(), heading)
                if (overlaps.isNotEmpty()) {
                    Diag.warn(
                        "queue",
                        "dewidebug ${overlaps.size} queue row(s) overlap in the layout at first=$first: " +
                            overlaps.take(LISTED).joinToString { (a, b) ->
                                "${a.key}@${a.offset}+${a.size} over ${b.key}@${b.offset}"
                            },
                    )
                }
            }
    }
}
