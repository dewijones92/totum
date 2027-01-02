package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.ui.common.coveredAtTheTop
import com.dewijones92.totum.ui.common.spansOnScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal fun playingRowIndex(entries: List<QueueEntry>, target: Int, collapsed: Set<String>): Int {
    val row = queueRows(entries, collapsed, dragging = false, playing = target)
        .indexOfFirst { it is QueueRowSpec.Entry && it.index == target }
    return ROWS_ABOVE_THE_QUEUE + row.coerceAtLeast(0)
}

/** When a list is moved to the playing row. */
internal enum class JumpWhen {
    ALWAYS,

    /** For a page that has just opened. */
    NOT_ALL_OF_IT_SHOWS,

    /** For one that somebody looks at: the row may be the one under their finger. */
    NONE_OF_IT_SHOWS,
}

private fun LazyListState.isDue(at: JumpWhen, key: Any): Boolean {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return true
    val top = layoutInfo.viewportStartOffset + coveredAtTheTop(spansOnScreen())
    val bottom = layoutInfo.viewportEndOffset
    return when (at) {
        JumpWhen.ALWAYS -> true
        JumpWhen.NOT_ALL_OF_IT_SHOWS -> item.offset < top || item.offset + item.size > bottom
        JumpWhen.NONE_OF_IT_SHOWS -> item.offset + item.size <= top || item.offset >= bottom
    }
}

internal fun toggledAll(groups: Set<String>, collapsed: Set<String>): Set<String> =
    if (groups.all { it in collapsed }) collapsed - groups else collapsed + groups

internal fun collapseAllLogged(groups: Set<String>, collapsed: Set<String>): Set<String> =
    toggledAll(groups, collapsed).also {
        Diag.log(
            "queue",
            "collapse all: ${it.size} of ${groups.size} group(s) now collapsed; " +
                "the playing item stays shown in its group",
        )
    }

internal suspend fun LazyListState.jumpTo(
    queue: String,
    row: Int,
    key: Any,
    why: String,
    at: JumpWhen = JumpWhen.ALWAYS,
) {
    if (!isDue(at, key)) {
        Diag.log("queue", "the playing item is already on screen on $queue ($why); not scrolling")
        return
    }
    scrollToItem(row.coerceAtLeast(0))
    val exact = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.index
    if (exact != null) scrollToItem(exact)
    val covered = coveredAtTheTop(spansOnScreen())
    if (exact != null && covered > 0) scrollToItem(exact, -covered)
    val end = if (exact == null) "still not on screen" else "found at $exact, ${covered}px below the top"
    Diag.log("queue", "jumped to the playing item on $queue ($why): row $row key=$key, $end")
}

@Composable
internal fun rememberJumpToPlaying(
    listState: LazyListState,
    surface: QueueSurface,
    collapsed: Set<String>,
    onCollapsedChange: (Set<String>) -> Unit,
): () -> Unit {
    val latest by rememberUpdatedState(Triple(surface.snapshot, surface.jumpTargetIndex, collapsed))
    return rememberJumpToPlayingRow(
        listState,
        surface.queue.name,
        jumpWhenOpened = true,
        ready = surface.jumpsOnOpen,
        playing = { latest.first.entries.getOrNull(latest.second)?.item?.item?.id },
    ) {
        val (snapshot, targetIndex, hidden) = latest
        val entry = snapshot.entries.getOrNull(targetIndex)
        if (entry == null) {
            null
        } else {
            val shown = entry.group?.id?.takeIf { it in hidden }?.let { hidden - it } ?: hidden
            if (shown != hidden) {
                onCollapsedChange(shown)
                Diag.log("queue", "expanded \"${entry.group?.title}\" to show the playing item")
            }
            PlayingSpot(playingRowIndex(snapshot.entries, targetIndex, shown), entry.item.item.id.value)
        }
    }
}

@Composable
internal fun rememberJumpToPlayingRow(
    listState: LazyListState,
    queue: String,
    jumpWhenOpened: Boolean,
    ready: Boolean = true,
    playing: () -> Any?,
    locate: () -> PlayingSpot?,
): () -> Unit {
    val scope = rememberCoroutineScope()
    val latestLocate by rememberUpdatedState(locate)
    val latestPlaying by rememberUpdatedState(playing)
    val latestQueue by rememberUpdatedState(queue)
    suspend fun go(why: String, at: JumpWhen) {
        val spot = latestLocate()
        if (spot == null) {
            Diag.log("queue", "no playing item to jump to on $latestQueue ($why)")
            return
        }
        withFrameNanos { }
        listState.jumpTo(latestQueue, spot.row, spot.key, why, at)
    }
    fun pressed() {
        scope.launch { go("the jump button", JumpWhen.ALWAYS) }
    }
    if (jumpWhenOpened) {
        LaunchedEffect(queue, ready) {
            if (!ready) {
                Diag.log("queue", "dewidebug the jump on open for $queue waits: no playing entry is known yet")
                return@LaunchedEffect
            }
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
            val before = latestPlaying()
            go("the queue opened", JumpWhen.NOT_ALL_OF_IT_SHOWS)
            val opened = listState.place()
            val another = withTimeoutOrNull(JUST_OPENED_MS) { snapshotFlow { latestPlaying() }.first { it != before } }
            if (another == null) return@LaunchedEffect
            if (listState.place() == opened) {
                go("another item started just after the queue opened", JumpWhen.NONE_OF_IT_SHOWS)
            } else {
                Diag.log("queue", "another item started just after $queue opened; the list was moved, so it stays")
            }
        }
    }
    return remember { { pressed() } }
}

private fun LazyListState.place() = firstVisibleItemIndex to firstVisibleItemScrollOffset

/**
 * An item that was asked for on another tab can become the playing one a moment after the queue is shown. Later than
 * this the page does not follow by itself: it would move, or unfold a group, under somebody who is reading it.
 */
internal const val JUST_OPENED_MS = 5_000L

@Composable
internal fun JumpToPlayingButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.testTag(JUMP_TO_PLAYING_TAG)) {
        Icon(Icons.Filled.MyLocation, contentDescription = stringResource(R.string.queue_jump_to_playing))
    }
}

internal const val ROWS_ABOVE_THE_QUEUE = 1
const val JUMP_TO_PLAYING_TAG = "queue-jump-to-playing"
const val COLLAPSE_ALL_TAG = "queue-collapse-all"
