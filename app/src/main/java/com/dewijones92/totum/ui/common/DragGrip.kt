package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import sh.calvin.reorderable.ReorderableCollectionItemScope

internal const val SHOWN_WAIT_MS = 200L

/** The one handle a row is dragged by, in the queue and in the pins: same picture, same buzzes. */
@Composable
internal fun DragGrip(
    scope: ReorderableCollectionItemScope,
    grip: GripHold,
    description: String,
    modifier: Modifier = Modifier,
    onPickedUp: () -> Unit = {},
    onDropped: () -> Unit = {},
) {
    val haptics = LocalHapticFeedback.current
    Icon(
        Icons.Filled.DragHandle,
        contentDescription = description,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = with(scope) {
            with(grip) { modifier.holdsGrip() }
                .draggableHandle(
                    onDragStarted = {
                        onPickedUp()
                        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    },
                    onDragStopped = {
                        onDropped()
                        haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                    },
                )
                .padding(horizontal = 8.dp)
        },
    )
}

/**
 * Waits until the screen has caught up with a move, and says whether it did. The next step of a drag is
 * worked out from what is drawn, so going on too early makes the row jump back and forth.
 */
internal suspend fun shownInTime(isShown: () -> Boolean): Boolean =
    withTimeoutOrNull(SHOWN_WAIT_MS) { snapshotFlow(isShown).first { it } } != null
