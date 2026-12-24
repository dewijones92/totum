package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueDrag
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.dragMove
import com.dewijones92.totum.data.queue.editFor
import com.dewijones92.totum.ui.common.GripHold
import kotlinx.coroutines.delay
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState

private const val SETTLE_WAIT_MS = 200L

@Stable
internal class QueueDragSession(val grip: GripHold, private val drop: (QueueEdit) -> Boolean) {
    var draggingGroup by mutableStateOf(false)
        private set
    var dragging by mutableStateOf(false)
        private set
    var preview by mutableStateOf<QueueEdit?>(null)
        private set
    private var pickedUp: String? = null
    private var moves = 0

    fun pickedUp(key: String, group: Boolean) {
        pickedUp = key
        moves = 0
        preview = null
        draggingGroup = group
        dragging = true
        Diag.log("queue", "drag picked up ${if (group) "group" else "item"} $key")
    }

    fun moved(fromKey: String, toKey: String, shown: QueueSnapshot): Boolean {
        moves++
        val drag = shown.dragMove(fromKey, toKey)
        if (drag is QueueDrag.Ignored) Diag.log("queue", "drag $fromKey over $toKey ignored: ${drag.why}")
        val edit = shown.editFor(drag) ?: return false
        preview = edit
        return true
    }

    fun released(key: String) {
        val edit = preview
        Diag.log(
            "queue",
            "drag released $key after $moves move(s)${if (key != pickedUp) " (picked up $pickedUp)" else ""}" +
                (edit?.let { ", so one edit: ${it.summary}" } ?: ", so nothing changes"),
        )
        pickedUp = null
        draggingGroup = false
        dragging = false
        if (edit != null && !drop(edit)) preview = null
    }

    fun settled(edit: QueueEdit, inTime: Boolean) {
        if (preview !== edit || dragging) return
        if (!inTime) Diag.log("queue", "drag: the queue had not taken it after ${SETTLE_WAIT_MS}ms: ${edit.summary}")
        preview = null
    }
}

internal class QueueRowDrag(
    val scope: ReorderableCollectionItemScope,
    val isDragging: Boolean,
    val key: String,
    val session: QueueDragSession,
)

@Composable
internal fun rememberShownQueue(
    live: QueueSnapshot,
    queueName: String,
    session: QueueDragSession,
): State<QueueSnapshot> {
    val latest = rememberUpdatedState(live)
    val shown = remember(session, queueName) {
        derivedStateOf { session.preview?.applyTo(latest.value, queueName) ?: latest.value }
    }
    val preview = session.preview
    LaunchedEffect(live, preview, session.dragging) {
        if (preview == null || session.dragging) return@LaunchedEffect
        val taken = shown.value.entries == live.entries
        if (!taken) delay(SETTLE_WAIT_MS)
        session.settled(preview, inTime = taken)
    }
    return shown
}

@Composable
internal fun rememberQueueReorder(
    listState: LazyListState,
    session: QueueDragSession,
    shown: State<QueueSnapshot>,
): ReorderableLazyListState {
    val haptics = LocalHapticFeedback.current
    return rememberReorderableLazyListState(listState) { from, to ->
        val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
        val toKey = to.key as? String ?: return@rememberReorderableLazyListState
        if (session.moved(fromKey, toKey, shown.value)) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }
}

@Composable
internal fun rememberQueueDragSession(changes: QueueChanges): QueueDragSession =
    remember(changes) { QueueDragSession(GripHold()) { changes.make(it) != null } }

@Composable
internal fun QueueDragHandle(
    drag: QueueRowDrag,
    description: String,
    modifier: Modifier = Modifier,
    group: Boolean = false,
    onPickedUp: () -> Unit = {},
    onDropped: () -> Unit = {},
) {
    val haptics = LocalHapticFeedback.current
    Icon(
        Icons.Filled.DragHandle,
        contentDescription = description,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = with(drag.scope) {
            with(drag.session.grip) { modifier.holdsGrip() }
                .draggableHandle(
                    onDragStarted = {
                        drag.session.pickedUp(drag.key, group)
                        onPickedUp()
                        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    },
                    onDragStopped = {
                        drag.session.released(drag.key)
                        onDropped()
                        haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                    },
                )
                .padding(horizontal = 8.dp)
        },
    )
}
