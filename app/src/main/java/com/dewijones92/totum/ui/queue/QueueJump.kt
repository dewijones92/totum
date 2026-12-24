package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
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
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.queue.PHONE_QUEUE
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal fun playingRowIndex(entries: List<QueueEntry>, target: Int, collapsed: Set<String>): Int {
    val row = queueRows(entries, collapsed, dragging = false, playing = target)
        .indexOfFirst { it is QueueRowSpec.Entry && it.index == target }
    return ROWS_ABOVE_THE_QUEUE + row.coerceAtLeast(0)
}

private fun LazyListState.isFullyShown(key: Any): Boolean {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
    return item.offset >= layoutInfo.viewportStartOffset && item.offset + item.size <= layoutInfo.viewportEndOffset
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
    onlyIfHidden: Boolean = false,
) {
    if (onlyIfHidden && isFullyShown(key)) {
        Diag.log("queue", "the playing item is already on screen on $queue ($why); not scrolling")
        return
    }
    scrollToItem(row.coerceAtLeast(0))
    val exact = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.index
    if (exact != null) scrollToItem(exact)
    Diag.log(
        "queue",
        "jumped to the playing item on $queue ($why): row $row key=$key, " +
            (exact?.let { "found at $it" } ?: "not on screen after scrolling there"),
    )
}

@Composable
internal fun rememberJumpToPlaying(
    listState: LazyListState,
    snapshot: QueueSnapshot,
    collapsed: Set<String>,
    onCollapsedChange: (Set<String>) -> Unit,
): () -> Unit {
    val latest by rememberUpdatedState(Triple(snapshot.entries, snapshot.currentIndex, collapsed))
    return rememberJumpToPlayingRow(listState, PHONE_QUEUE, jumpWhenOpened = true) {
        val (now, at, hidden) = latest
        val entry = now.getOrNull(at)
        if (entry == null) {
            null
        } else {
            val shown = entry.group?.id?.takeIf { it in hidden }?.let { hidden - it } ?: hidden
            if (shown != hidden) {
                onCollapsedChange(shown)
                Diag.log("queue", "expanded \"${entry.group?.title}\" to show the playing item")
            }
            PlayingSpot(playingRowIndex(now, at, shown), entry.item.item.id.value)
        }
    }
}

@Composable
internal fun rememberJumpToPlayingRow(
    listState: LazyListState,
    queue: String,
    jumpWhenOpened: Boolean,
    ready: Boolean = true,
    locate: () -> PlayingSpot?,
): () -> Unit {
    val scope = rememberCoroutineScope()
    val latestLocate by rememberUpdatedState(locate)
    val latestQueue by rememberUpdatedState(queue)
    fun go(why: String, onlyIfHidden: Boolean) {
        val spot = latestLocate()
        if (spot == null) {
            Diag.log("queue", "no playing item to jump to on $latestQueue ($why)")
            return
        }
        scope.launch {
            withFrameNanos { }
            listState.jumpTo(latestQueue, spot.row, spot.key, why, onlyIfHidden)
        }
    }
    if (jumpWhenOpened) {
        LaunchedEffect(queue, ready) {
            if (!ready) {
                Diag.log("queue", "dewidebug the jump on open for $queue waits: no playing entry is known yet")
                return@LaunchedEffect
            }
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
            go("the queue opened", onlyIfHidden = true)
        }
    }
    return remember { { go("the jump button", onlyIfHidden = false) } }
}

@Composable
internal fun JumpToPlayingButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.testTag(JUMP_TO_PLAYING_TAG)) {
        Icon(Icons.Filled.MyLocation, contentDescription = stringResource(R.string.queue_jump_to_playing))
    }
}

@Composable
internal fun CollapseAllButton(allCollapsed: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.testTag(COLLAPSE_ALL_TAG)) {
        Icon(
            if (allCollapsed) Icons.Filled.UnfoldMore else Icons.Filled.UnfoldLess,
            contentDescription = stringResource(
                if (allCollapsed) R.string.queue_expand_all else R.string.queue_collapse_all
            ),
        )
    }
}

internal const val ROWS_ABOVE_THE_QUEUE = 1
const val JUMP_TO_PLAYING_TAG = "queue-jump-to-playing"
const val COLLAPSE_ALL_TAG = "queue-collapse-all"
