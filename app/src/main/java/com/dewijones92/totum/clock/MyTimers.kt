package com.dewijones92.totum.clock

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.pins.HomeScreenShortcuts
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import com.dewijones92.totum.ui.common.MoreAction
import com.dewijones92.totum.ui.common.MoreItem
import com.dewijones92.totum.ui.common.rememberRemoveWithUndo
import com.dewijones92.totum.ui.common.rememberTelling
import com.dewijones92.totum.ui.settings.QuestCard

@Composable
internal fun MyTimers(ready: List<ReadyTimer>, clock: ClockController, onBig: (BigOf) -> Unit) {
    val context = LocalContext.current
    val shortcuts = remember(context) { HomeScreenShortcuts(context) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val start = rememberStarter(clock, "a ready-made timer") { onBig(BigOf.Timer(it)) }
    QuestCard(Icons.Outlined.Bookmarks, stringResource(R.string.clock_my_timers)) {
        if (ready.isEmpty()) Text(stringResource(R.string.clock_my_timers_none))
        ready.forEachIndexed { i, timer ->
            ReadyRow(
                timer,
                onStart = {
                    val going = clock.view.value.going(timer.id)
                    if (going != null) onBig(BigOf.Timer(going.id)) else start(timer.face, timer.lengthMs, timer.id)
                },
                menu = readyMenu(
                    timer,
                    clock,
                    shortcuts,
                    neighbours = Neighbours(ready.getOrNull(i - 1)?.id, ready.getOrNull(i + 1)?.id),
                ) { editing = timer.id },
            )
        }
    }
    ready.firstOrNull { it.id == editing }?.let { timer ->
        TimerEditor(R.string.clock_edit, timer.face, timer.lengthMs, onDismiss = { editing = null }) { face, lengthMs ->
            val changed = timer.copy(face = face, lengthMs = lengthMs)
            val kept = !clock.tell(ClockEvent.KeepReady(changed), "the timers page").refused
            if (kept) {
                editing = null
                shortcuts.refresh(context.doorOf(changed))
            }
            kept
        }
    }
}

@Composable
private fun ReadyRow(timer: ReadyTimer, onStart: () -> Unit, menu: List<MoreItem>) {
    val resources = LocalResources.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = onStart,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("$READY_TAG-${timer.id}"),
        ) {
            val length = resources.lengthWords(timer.lengthMs)
            val title = resources.title(timer.face, timer.lengthMs)
            Text(
                if (timer.face.name.isEmpty()) title else "$title · $length",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        MoreAction(menu)
    }
}

private class Neighbours(val above: String?, val below: String?)

@Composable
private fun readyMenu(
    timer: ReadyTimer,
    clock: ClockController,
    shortcuts: HomeScreenShortcuts,
    neighbours: Neighbours,
    onEdit: () -> Unit,
): List<MoreItem> {
    val context = LocalContext.current
    val delete = rememberReadyRemover(clock)
    val telling = rememberTelling()
    val noPins = stringResource(R.string.clock_home_screen_not)
    fun move(to: String) = clock.tell(ClockEvent.MoveReady(timer.id, to), "the timers page")
    return listOfNotNull(
        MoreItem(stringResource(R.string.clock_edit), Icons.Outlined.Edit, "clock-ready-edit", onClick = onEdit),
        neighbours.above?.let { above ->
            MoreItem(stringResource(R.string.clock_move_up), Icons.Outlined.ArrowUpward, "clock-ready-up") {
                move(above)
            }
        },
        neighbours.below?.let { below ->
            MoreItem(stringResource(R.string.clock_move_down), Icons.Outlined.ArrowDownward, "clock-ready-down") {
                move(below)
            }
        },
        MoreItem(stringResource(R.string.clock_home_screen), Icons.Outlined.Home, "clock-ready-home") {
            if (!shortcuts.requestPin(context.doorOf(timer))) telling.failed(noPins, ClockController.TAG)
        },
        MoreItem(stringResource(R.string.clock_delete), Icons.Outlined.Delete, "clock-ready-delete") { delete(timer) },
    )
}

@Composable
private fun rememberReadyRemover(clock: ClockController): (ReadyTimer) -> Unit {
    val resources = LocalResources.current
    return rememberRemoveWithUndo(
        offers = LocalSnackbarOffers.current,
        undoLabel = stringResource(R.string.clock_undo),
        tag = ClockController.TAG,
        duration = SnackbarDuration.Long,
        removedMessage = { gone: Pair<ReadyTimer, Int> ->
            resources.getString(R.string.clock_deleted, resources.title(gone.first.face, gone.first.lengthMs))
        },
        remove = { timer: ReadyTimer ->
            val place = clock.view.value.ready.indexOfFirst { it.id == timer.id }
            (timer to place).takeUnless { clock.tell(ClockEvent.DeleteReady(timer.id), "the timers page").refused }
        },
        restore = { (timer, place) -> clock.tell(ClockEvent.KeepReady(timer, place), "undo") },
    )
}

internal const val READY_TAG = "clock-ready"
