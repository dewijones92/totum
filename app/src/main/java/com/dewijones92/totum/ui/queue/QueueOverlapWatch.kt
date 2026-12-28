package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ui.common.RowSpan
import com.dewijones92.totum.ui.common.spansOnScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private const val SETTLE_MS = 800L
private const val TOLERANCE_PX = 1
private const val LISTED = 3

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
