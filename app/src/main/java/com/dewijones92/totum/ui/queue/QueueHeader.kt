package com.dewijones92.totum.ui.queue

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.ItemFilters
import com.dewijones92.totum.targets.SendToTarget
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.ui.common.ActionsHeader
import com.dewijones92.totum.ui.common.FilterToggle
import com.dewijones92.totum.ui.common.ListFilter
import com.dewijones92.totum.ui.common.MediaSort
import com.dewijones92.totum.ui.common.MoreItem
import com.dewijones92.totum.ui.common.destructiveTexts
import com.dewijones92.totum.ui.common.exploreItem
import com.dewijones92.totum.ui.common.rememberHoldToConfirmAsk
import com.dewijones92.totum.ui.common.rememberSortItem
import com.dewijones92.totum.ui.common.switchListeningItem

@Composable
internal fun QueueHeader(
    container: AppContainer,
    actions: QueueActions,
    shuffles: QueueShuffles,
    onJump: () -> Unit,
    listFilter: ListFilter,
    filters: MutableState<ItemFilters>,
) {
    val surface = actions.surface
    val entries = surface.snapshot.entries
    val addedKnown = remember(entries) { entries.any { it.addedAt != null } }
    val sort = rememberSortItem(
        options = MediaSort.offered(addedKnown),
        current = MediaSort.AS_LISTED,
        label = { it.labelRes },
        onSelect = { order -> if (surface.snapshot.upNext.size > 1) actions.changes.sort(order, null) },
        filters = filters.value,
        onFilters = { filters.value = it },
    )
    val onThePhone = surface.phone != null
    val more = shuffleItems(shuffles) + listOfNotNull(
        sort,
        putInOrderItem(actions),
        collapseAllItem(actions),
        if (onThePhone) sendToItem(container.sendToTarget, container.targets, surface.plays) else null,
        if (onThePhone) switchListeningItem("queue header") else null,
        if (onThePhone) exploreItem("queue header") else null,
        clearAllItem(actions),
    )
    ActionsHeader(title = stringResource(R.string.queue_title), more = more) {
        FilterToggle(listFilter, entries.size)
        if (surface.canJumpToCurrent) JumpToPlayingButton(onJump)
    }
}

@Composable
private fun shuffleItems(shuffles: QueueShuffles): List<MoreItem> {
    val upNext = shuffles.upNextOrNull ?: return emptyList()
    val shuffle = Icons.Filled.Shuffle
    return listOfNotNull(
        MoreItem(stringResource(R.string.queue_shuffle_up_next), shuffle, SHUFFLE_UP_NEXT_TAG, onClick = upNext),
        shuffles.groupsOrNull?.let {
            MoreItem(stringResource(R.string.queue_shuffle_groups), shuffle, SHUFFLE_GROUPS_TAG, onClick = it)
        },
    )
}

@Composable
private fun putInOrderItem(actions: QueueActions): MoreItem? {
    val picks = actions.orderPicks
    if (actions.surface.snapshot.entries.size < 2 || picks.active) return null
    return MoreItem(stringResource(R.string.queue_put_in_order), Icons.Filled.FormatListNumbered, PUT_IN_ORDER_TAG) {
        actions.selection.clear("put in order started")
        picks.begin(emptyList(), "the header")
    }
}

@Composable
private fun collapseAllItem(actions: QueueActions): MoreItem? {
    val entries = actions.surface.snapshot.entries
    val groupIds = remember(entries) { entries.mapNotNullTo(linkedSetOf()) { it.group?.id } }
    if (groupIds.isEmpty()) return null
    val groups = actions.groups
    val allCollapsed = groupIds.all(groups::isCollapsed)
    return MoreItem(
        label = stringResource(if (allCollapsed) R.string.queue_expand_all else R.string.queue_collapse_all),
        icon = if (allCollapsed) Icons.Filled.UnfoldMore else Icons.Filled.UnfoldLess,
        tag = COLLAPSE_ALL_TAG,
    ) { groups.toggleAll(groupIds) }
}

@Composable
private fun sendToItem(sender: SendToTarget, targets: TargetsRepository, playingFromQueue: Boolean): MoreItem? {
    val states by targets.targets.collectAsStateWithLifecycle()
    if (!playingFromQueue || states.isEmpty()) return null
    val devices = states.map { state ->
        MoreItem(state.target.chipLabel(state.power), state.target.kind.icon()) { sender.send(state.target.id) }
    }
    return MoreItem(stringResource(R.string.target_send_to), Icons.Outlined.Cast, SEND_TO_TAG, choices = devices)
}

@Composable
private fun clearAllItem(actions: QueueActions): MoreItem? {
    val count = actions.surface.snapshot.entries.size
    val confirm = rememberHoldToConfirmAsk()
    if (count == 0) return null
    val texts = destructiveTexts(R.plurals.queue_clear_confirm, count, R.string.queue_clear_all)
    return MoreItem(stringResource(R.string.queue_clear_all), Icons.Outlined.DeleteSweep, CLEAR_ALL_TAG) {
        confirm(texts) { actions.changes.make(QueueEdit.Clear) }
    }
}

const val SHUFFLE_UP_NEXT_TAG = "queue-shuffle-up-next"
const val SHUFFLE_GROUPS_TAG = "queue-shuffle-groups"
const val SEND_TO_TAG = "queue-send-to"
const val CLEAR_ALL_TAG = "queue-clear-all"
