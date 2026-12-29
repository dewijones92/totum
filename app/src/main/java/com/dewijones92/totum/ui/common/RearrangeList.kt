package com.dewijones92.totum.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState

/** The order a [RearrangeList] shows and changes. Its owner keeps it: the list holds no copy. */
internal class Rearrangement<T : Any>(
    val rows: List<T>,
    val keyOf: (T) -> String,
    /** The keys as the owner has them, which [rows] shows a moment later. */
    val keysNow: () -> List<String>,
    /** Puts the first row in the place of the second. True for a step of a drag, of which there are many. */
    val move: (key: String, toPlaceOf: String, dragging: Boolean) -> Unit,
    val onPickedUp: (String) -> Unit,
    val onDropped: (String) -> Unit,
    /** What a screen reader says of a row besides its words, and can do with it besides moving it by one. */
    val spoken: ((T) -> String)? = null,
    val moreActions: (T) -> List<CustomAccessibilityAction> = { emptyList() },
)

internal class RearrangeLook(
    val diagTag: String,
    val listTag: String,
    val rowTag: (String) -> String,
    val gripTag: (String) -> String,
    val padding: PaddingValues,
    val spacing: Dp,
    /** Whether holding the row picks it up too, and not only its grip. */
    val heldByTheRow: Boolean = false,
)

/** Small rows with a grip each, for putting things in order: the pins, and the numbered rows of a queue (ADR 233). */
@Composable
internal fun <T : Any> RearrangeList(
    order: Rearrangement<T>,
    look: RearrangeLook,
    modifier: Modifier = Modifier,
    top: @Composable () -> Unit = { Spacer(Modifier.height(0.dp)) },
    row: @Composable RowScope.(T) -> Unit,
) {
    val listState = rememberLazyListState()
    val reorder = rememberReorder(listState, order, look.diagTag)
    val grip = remember { GripHold() }
    val haptics = LocalHapticFeedback.current
    LazyColumn(state = listState, modifier = modifier.testTag(look.listTag)) {
        // The list scrolls to keep its first row in view, so without this, dragging that row takes
        // the whole list with it.
        item(key = LIST_TOP_KEY) { top() }
        itemsIndexed(order.rows, key = { _, item -> order.keyOf(item) }) { index, item ->
            val key = order.keyOf(item)
            ReorderableItem(reorder, key) { dragging ->
                val held = if (look.heldByTheRow) {
                    Modifier.pickedUpWhenHeld(this, haptics, { order.onPickedUp(key) }, { order.onDropped(key) })
                } else {
                    Modifier
                }
                RowToRearrange(order, look, index, dragging, held) {
                    row(item)
                    DragGrip(
                        scope = this@ReorderableItem,
                        grip = grip,
                        description = stringResource(R.string.queue_reorder),
                        modifier = Modifier.testTag(look.gripTag(key)).size(GRIP_SIZE),
                        onPickedUp = { order.onPickedUp(key) },
                        onDropped = { order.onDropped(key) },
                    )
                }
            }
        }
    }
}

@Composable
private fun <T : Any> RowToRearrange(
    order: Rearrangement<T>,
    look: RearrangeLook,
    index: Int,
    dragging: Boolean,
    modifier: Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val up = stringResource(R.string.pin_move_up)
    val down = stringResource(R.string.pin_move_down)
    val item = order.rows[index]
    val key = order.keyOf(item)
    fun overThe(neighbour: Int, label: String) = order.rows.getOrNull(neighbour)?.let { other ->
        accessible(label) { order.move(key, order.keyOf(other), false) }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(look.spacing),
        modifier = modifier
            .fillMaxWidth()
            .background(if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
            .testTag(look.rowTag(key))
            .semantics(mergeDescendants = true) {
                order.spoken?.let { stateDescription = it(item) }
                customActions = listOfNotNull(overThe(index - 1, up), overThe(index + 1, down)) +
                    order.moreActions(item)
            }
            .padding(look.padding),
        content = content,
    )
}

private fun Modifier.pickedUpWhenHeld(
    scope: ReorderableCollectionItemScope,
    haptics: HapticFeedback,
    onPickedUp: () -> Unit,
    onDropped: () -> Unit,
): Modifier = with(scope) {
    this@pickedUpWhenHeld.longPressDraggableHandle(
        onDragStarted = {
            onPickedUp()
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        },
        onDragStopped = {
            onDropped()
            haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
        },
    )
}

@Composable
private fun <T : Any> rememberReorder(
    listState: LazyListState,
    order: Rearrangement<T>,
    diagTag: String,
): ReorderableLazyListState {
    val haptics = LocalHapticFeedback.current
    val latest by rememberUpdatedState(order)
    return rememberReorderableLazyListState(listState) { from, to ->
        val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
        val toKey = to.key as? String ?: return@rememberReorderableLazyListState
        latest.move(fromKey, toKey, true)
        val target = latest.keysNow()
        if (!shownInTime { latest.rows.map(latest.keyOf) == target }) {
            Diag.log(diagTag, "drag $fromKey over $toKey: the list had not shown the move after ${SHOWN_WAIT_MS}ms")
        }
        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }
}

internal fun accessible(label: String, act: () -> Unit) = CustomAccessibilityAction(label) {
    act()
    true
}

private const val LIST_TOP_KEY = "rearrange-top"
private val GRIP_SIZE = 48.dp
