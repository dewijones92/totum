package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.data.queue.GroupDestination
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.ui.common.MediaSort
import com.dewijones92.totum.ui.common.SortAndFilterSheet
import com.dewijones92.totum.ui.common.destructiveTexts
import com.dewijones92.totum.ui.common.rememberHoldToConfirmAsk
import com.dewijones92.totum.ui.common.rememberShuffleAsk

@Composable
internal fun GroupMenuButton(model: GroupHeaderModel, actions: GroupHeaderActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { open = true },
            modifier = if (model.isFirstRun) Modifier.testTag(queueGroupMenuTag(model.groupId)) else Modifier,
        ) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.queue_group_menu, model.title))
        }
        GroupMenu(model, actions, open) { open = false }
    }
}

/** What can be done with a group: the one list of it, for the group's heading and for the menu of a row in it. */
@Suppress("CyclomaticComplexMethod")
@Composable
private fun GroupMenu(model: GroupHeaderModel, actions: GroupHeaderActions, open: Boolean, close: () -> Unit) {
    var sorting by remember { mutableStateOf(false) }
    val confirm = rememberHoldToConfirmAsk()
    val removeTexts = destructiveTexts(R.plurals.queue_group_remove_confirm, model.count, R.string.queue_remove_group)
    if (sorting) {
        actions.onSort?.let { sort ->
            SortAndFilterSheet(
                MediaSort.offered(model.addedKnown),
                MediaSort.AS_LISTED,
                { it.labelRes },
                sort,
                null,
                null
            ) {
                sorting = false
            }
        }
    }
    DropdownMenu(expanded = open, onDismissRequest = close) {
        MenuItem(R.string.queue_play_next, close) { actions.onMove(GroupDestination.NEXT) }
        MenuItem(R.string.queue_move_to_top, close) { actions.onMove(GroupDestination.TOP) }
        MenuItem(R.string.queue_move_to_bottom, close) { actions.onMove(GroupDestination.BOTTOM) }
        if (model.count > 1) MenuItem(R.string.queue_group_shuffle, close, actions.onShuffle)
        if (model.count > 1 && actions.onSort != null) MenuItem(R.string.queue_group_sort, close) { sorting = true }
        actions.onPullNew?.let { MenuItem(R.string.queue_group_pull_new, close, it) }
        actions.onSetDownload?.let { set ->
            val label = if (model.downloading) R.string.queue_group_stop_download else R.string.queue_group_download
            MenuItem(label, close) { set(!model.downloading) }
        }
        actions.onPickDownloads?.let { MenuItem(R.string.queue_group_download_pick, close, it) }
        actions.onKeepAtHome?.let { keep -> KeepAtHomeItems(actions.homeAhead, keep, close) }
        actions.onShare?.let { MenuItem(R.string.share_list, close, it) }
        actions.onSendToPhone?.let { MenuItem(R.string.send_to_phone, close, it) }
        actions.onSelect?.let { MenuItem(R.string.queue_group_select, close, it) }
        actions.onStartAgain?.let { MenuItem(R.string.queue_group_start_again, close, it) }
        MenuItem(R.string.queue_remove_group, close) { confirm(removeTexts, actions.onRemove) }
    }
}

/** The same menu over the full player, which has no queue page around it. */
@Composable
internal fun GroupMenuInThePlayer(
    container: AppContainer,
    surface: QueueSurface,
    group: QueueGroup,
    open: Boolean,
    onClose: () -> Unit,
) {
    val changes = rememberQueueChanges(surface.queue)
    val ask = rememberShuffleAsk(container.appPreferences, offersRandomStarts = surface.phone != null)
    val actions = rememberGroupActions(container, surface, changes, QueueShuffles(container, surface, changes, ask))
    GroupMenuOfRow(group, surface.snapshot, surface.phone, actions, open, onClose)
}

/** The heading's own menu, opened from a row in the group. */
@Composable
internal fun GroupMenuOfRow(
    group: QueueGroup,
    queue: QueueSnapshot,
    phone: PhoneQueueTools?,
    actionsOf: (String) -> GroupHeaderActions,
    open: Boolean,
    onClose: () -> Unit,
) {
    val model = remember(group, queue.entries) {
        GroupHeaderModel(
            groupId = group.id,
            isFirstRun = false,
            title = group.title,
            count = queue.entries.count { it.group?.id == group.id },
            collapsed = false,
            containsNowPlaying = false,
            draggable = false,
            addedKnown = queue.entries.any { it.addedAt != null },
        )
    }
    val downloading = phone?.downloading?.invoke(group.id) == true
    GroupMenu(model.copy(downloading = downloading), actionsOf(group.id), open, onClose)
}

@Composable
private fun MenuItem(label: Int, close: () -> Unit, action: () -> Unit) = MenuItem(stringResource(label), close, action)

@Composable
private fun MenuItem(label: String, close: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, onClick = {
        close()
        action()
    })
}

@Composable
private fun KeepAtHomeItems(keeping: Int?, keep: (Int?) -> Unit, close: () -> Unit) {
    if (keeping != null) {
        MenuItem(pluralStringResource(R.plurals.queue_group_home_ahead_stop, keeping, keeping), close) { keep(null) }
        return
    }
    HOME_AHEAD_CHOICES.forEach { count ->
        MenuItem(pluralStringResource(R.plurals.queue_group_home_ahead, count, count), close) { keep(count) }
    }
}

private val HOME_AHEAD_CHOICES = listOf(2, 5)
