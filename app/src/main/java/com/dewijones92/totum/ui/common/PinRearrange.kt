package com.dewijones92.totum.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.pins.PinStore
import com.dewijones92.totum.pins.titleThrough
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState

const val PIN_REARRANGE_BUTTON_TAG: String = "pin-rearrange"
const val PIN_REARRANGE_LIST_TAG: String = "pin-rearrange-list"

fun pinRearrangeRowTag(key: String): String = "pin-rearrange-row:$key"
fun pinRearrangeGripTag(key: String): String = "pin-rearrange-grip:$key"

/** Hosts the Rearrange sheet once for the whole app, and returns what opens it. */
@Composable
internal fun rememberPinRearranging(store: PinStore): (String) -> Unit {
    var open by rememberSaveable { mutableStateOf(false) }
    if (open) {
        RearrangePinsSheet(store) {
            Diag.log("pin", "closed Rearrange; order, front first: ${store.pins.value.asReversed().map { it.key }}")
            open = false
        }
    }
    return { from ->
        Diag.log("pin", "opened Rearrange from the $from with ${store.pins.value.size} pins")
        open = true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RearrangePinsSheet(store: PinStore, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        RearrangePins(store)
    }
}

/** The pins as a list, front of the row at the top. Every move is kept as it is made, so there is no Save. */
@Composable
internal fun RearrangePins(store: PinStore, modifier: Modifier = Modifier) {
    val pins by store.pins.collectAsStateWithLifecycle()
    val frontFirst = remember(pins) { pins.asReversed() }
    val listState = rememberLazyListState()
    val reorder = rememberPinReorder(listState, store) { pins }
    val grip = remember { GripHold() }
    Column(modifier) {
        Text(
            text = stringResource(R.string.pin_rearrange),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Text(
            text = stringResource(R.string.pin_rearrange_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f, fill = false).testTag(PIN_REARRANGE_LIST_TAG),
        ) {
            // The list scrolls to keep its first row in view, so without this, dragging that row takes
            // the whole list with it.
            item(key = LIST_TOP_KEY) { Spacer(Modifier.height(0.dp)) }
            itemsIndexed(frontFirst, key = { _, pin -> pin.key }) { index, pin ->
                ReorderableItem(reorder, pin.key) { dragging ->
                    PinToRearrange(
                        pin = pin,
                        dragging = dragging,
                        onMoveUp = frontFirst.getOrNull(index - 1)?.let { { store.move(pin.key, it.key) } },
                        onMoveDown = frontFirst.getOrNull(index + 1)?.let { { store.move(pin.key, it.key) } },
                    ) {
                        DragGrip(
                            scope = this,
                            grip = grip,
                            description = stringResource(R.string.queue_reorder),
                            modifier = Modifier.testTag(pinRearrangeGripTag(pin.key)).size(GRIP_SIZE),
                            onPickedUp = { Diag.log("pin", "drag picked up ${pin.key}") },
                            onDropped = { Diag.log("pin", "drag released ${pin.key}") },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberPinReorder(
    listState: LazyListState,
    store: PinStore,
    shown: () -> List<Pin>,
): ReorderableLazyListState {
    val haptics = LocalHapticFeedback.current
    return rememberReorderableLazyListState(listState) { from, to ->
        val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
        val toKey = to.key as? String ?: return@rememberReorderableLazyListState
        store.move(fromKey, toPlaceOf = toKey)
        val target = store.pins.value
        if (!shownInTime { shown() == target }) {
            Diag.log("pin", "drag $fromKey over $toKey: the list had not shown the move after ${SHOWN_WAIT_MS}ms")
        }
        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }
}

@Composable
private fun PinToRearrange(
    pin: Pin,
    dragging: Boolean,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    grip: @Composable () -> Unit,
) {
    val up = stringResource(R.string.pin_move_up)
    val down = stringResource(R.string.pin_move_down)
    val item = remember(pin) { (pin as? Pin.Item)?.playable()?.item }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
            .testTag(pinRearrangeRowTag(pin.key))
            .semantics(mergeDescendants = true) {
                customActions = listOfNotNull(
                    onMoveUp?.let { accessible(up, it) },
                    onMoveDown?.let { accessible(down, it) },
                )
            }
            .padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    ) {
        MediaThumbnail(
            url = pin.artUrl?.let(HttpUrl::parse),
            contentDescription = null,
            modifier = Modifier.size(ART_SIZE),
            blurred = item?.face()?.blurThumbnail == true,
        )
        Column(Modifier.weight(1f)) {
            Text(text = pin.titleThrough(LocalItemShield.current), style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(pin.kindWords()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PinFacts(pin, ShownOn.PICKER, kindInWords = true)
        }
        grip()
    }
}

private fun accessible(label: String, move: () -> Unit) = CustomAccessibilityAction(label) {
    move()
    true
}

private const val LIST_TOP_KEY = "pin-rearrange-top"
private val ART_SIZE = 48.dp
private val GRIP_SIZE = 48.dp
