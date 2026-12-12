package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.ui.common.ActionsHeader
import com.dewijones92.totum.ui.common.scrollsAway

internal const val REMOTE_ITEMS_ABOVE_ENTRIES = 2

internal fun remoteRowKey(entry: TargetEntry, index: Int): String = "${entry.item.itemId}#$index"

internal fun remotePlayingSpot(entries: List<TargetEntry>, at: Int): PlayingSpot? {
    val entry = entries.getOrNull(at) ?: return null
    return PlayingSpot(REMOTE_ITEMS_ABOVE_ENTRIES + at, remoteRowKey(entry, at))
}

internal fun remoteQueueShowsJump(state: TargetState): Boolean = state.at in state.entries.indices

internal fun TargetState.progressOrNull(): Float? =
    durationMs?.takeIf { it > 0 }?.let { (positionMs.toFloat() / it).coerceIn(0f, 1f) }

@Composable
internal fun rememberJumpToPlayingOnTarget(listState: LazyListState, state: TargetState): () -> Unit {
    val latest by rememberUpdatedState(state)
    return rememberJumpToPlayingRow(
        listState,
        "target ${state.target.id}",
        jumpWhenOpened = true,
        ready = remoteQueueShowsJump(state),
    ) {
        val now = latest
        Diag.log(
            "queue",
            "jump asked on target ${now.target.id}: playing entry ${now.at} of ${now.entries.size}; " +
                "scrolling only, nothing is sent to the target",
        )
        remotePlayingSpot(now.entries, now.at)
    }
}

@Composable
internal fun RemoteQueueHeader(onJump: (() -> Unit)?, onPutInOrder: (() -> Unit)? = null) {
    ActionsHeader(title = stringResource(R.string.queue_title), modifier = Modifier.scrollsAway()) {
        onJump?.let { JumpToPlayingButton(it) }
        onPutInOrder?.let { PutInOrderButton(it) }
    }
}
