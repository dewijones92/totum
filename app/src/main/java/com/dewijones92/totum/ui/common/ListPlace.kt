package com.dewijones92.totum.ui.common

import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import com.dewijones92.totum.common.Diag

/**
 * Where the reader is in a list with headings that stay at the top (ADR 325).
 *
 * A LazyColumn follows its first row. When that row is folded away, moved or removed there is nothing left to follow,
 * or the list follows it somewhere else. So the place is chosen before the change is made, and taken in the same frame
 * that first draws the change.
 */
@Stable
internal class ListPlace(val list: LazyListState, private val clock: () -> Long = SystemClock::uptimeMillis) {

    /** How tall each heading is when it is not short, see [HeldAtTheTop]. */
    val wholeHeights = mutableStateMapOf<Any, Int>()

    private var rows: Any? = null
    private var waiting: Waiting? = null

    /** The next time the rows are others, [top] says which item goes to the top. [what] is for the log. */
    fun showNext(what: String, top: () -> Top?) {
        waiting = Waiting(what, top, rows, list.firstVisibleItemIndex, clock())
    }

    /** The change was not made after all. */
    fun forget() {
        waiting = null
    }

    /** [now] stands for the rows of the list, in the frame that draws them. */
    fun drawn(now: Any) {
        rows = now
        val asked = waiting ?: return
        if (now == asked.before) return
        waiting = null
        val top = asked.top()
        val moved = asked.firstItem != list.firstVisibleItemIndex
        val late = clock() - asked.at > WAIT_MS
        Diag.log(
            "lists",
            "dewidebug the list goes to item ${top?.item} for ${asked.what} [scrolled since=$moved late=$late]",
        )
        if (top == null || moved || late) return
        val under = if (top.underAHeading) coveredAtTheTop(list.spansOnScreen()) else 0
        list.requestScrollToItem(top.item, -under)
    }

    class Top(val item: Int, val underAHeading: Boolean = false)

    private class Waiting(
        val what: String,
        val top: () -> Top?,
        val before: Any?,
        val firstItem: Int,
        val at: Long,
    )

    private companion object {
        const val WAIT_MS = 5_000L
    }
}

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
