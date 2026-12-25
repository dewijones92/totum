package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.blocks
import com.dewijones92.totum.data.queue.togetherTitle
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.ItemFilters
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.searchableText
import com.dewijones92.totum.ui.common.ActionsHeader
import com.dewijones92.totum.ui.common.BulkAction
import com.dewijones92.totum.ui.common.CountRecompositions
import com.dewijones92.totum.ui.common.ExploreToggle
import com.dewijones92.totum.ui.common.FilterField
import com.dewijones92.totum.ui.common.FilterToggle
import com.dewijones92.totum.ui.common.ListFilter
import com.dewijones92.totum.ui.common.LocalDownloadStates
import com.dewijones92.totum.ui.common.LocalLongPressHeldElsewhere
import com.dewijones92.totum.ui.common.MediaSort
import com.dewijones92.totum.ui.common.NoFilterMatches
import com.dewijones92.totum.ui.common.SelectableMediaList
import com.dewijones92.totum.ui.common.SortControl
import com.dewijones92.totum.ui.common.SwitchListeningButton
import com.dewijones92.totum.ui.common.destructiveTexts
import com.dewijones92.totum.ui.common.filter
import com.dewijones92.totum.ui.common.filteredByItems
import com.dewijones92.totum.ui.common.rememberHoldToConfirmAsk
import com.dewijones92.totum.ui.common.rememberItemFilters
import com.dewijones92.totum.ui.common.rememberListFilter
import com.dewijones92.totum.ui.common.rememberSelection
import com.dewijones92.totum.ui.common.rememberShuffleAsk
import com.dewijones92.totum.ui.common.rememberSnackbarOffers
import com.dewijones92.totum.ui.common.scrollsAway
import kotlinx.coroutines.flow.map

@Composable
internal fun QueuePage(container: AppContainer, surface: QueueSurface, modifier: Modifier = Modifier) {
    CountRecompositions("queue")
    val snackbar = remember { SnackbarHostState() }
    val changes = rememberQueueChanges(surface.queue, rememberSnackbarOffers(snackbar))
    val entries = surface.snapshot.entries
    val listState = rememberLazyListState()
    val listFilter = rememberListFilter("queue")
    ForgetTheFilterWhenTheQueueEmpties(entries.isEmpty(), listFilter)
    val filters = rememberItemFilters("queue")
    val folded = rememberSaveable { mutableStateOf(emptySet<String>()) }
    val groups = remember(folded) { GroupCollapse(folded) }
    val jump = rememberJumpToPlaying(listState, surface, groups.collapsedIds) { folded.value = it }
    val selection = rememberSelection("queue")
    val picks = rememberOrderPicks(surface.queue.name)
    LaunchedEffect(entries, picks.active) {
        if (picks.active) picks.retainOnly(entries.mapTo(HashSet()) { it.item.item.id.value })
    }
    val ask = rememberShuffleAsk(container.appPreferences, offersRandomStarts = surface.phone != null)
    val shuffles = QueueShuffles(container, surface, changes, ask)
    val session = rememberQueueDragSession(changes)
    val actions = rememberQueueActions(container, surface, changes, session, groups, shuffles, selection, picks)

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            QueueHeader(container, actions, shuffles, jump, listFilter, filters)
            if (picks.active) PutInOrderBar(picks, onDone = { changes.putInOrder(picks) })
            if (entries.isEmpty()) {
                surface.empty()
            } else {
                if (surface.phone != null) {
                    val downloads = LocalDownloadStates.current
                    QueueOfflineSummary(container, entries, downloads, filters, Modifier.scrollsAway())
                }
                FilterableQueue(listFilter, filters.value, listState, actions)
            }
        }
        SnackbarHost(hostState = snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun FilterableQueue(
    listFilter: ListFilter,
    filters: ItemFilters,
    listState: LazyListState,
    actions: QueueActions,
) {
    val surface = actions.surface
    val entries = surface.snapshot.entries
    val indexed = remember(entries) { entries.withIndex().toList() }
    val matches = listFilter.filter(
        indexed.filteredByItems(filters, playable = { it.value.item }) { it.value.item.item },
        { it.value.item.item.searchableText }
    )
    val filtering = listFilter.filtering || filters.isActive
    FilterField(listFilter, matches.size, entries.size, hosted = true)
    val togetherTitle = stringResource(R.string.queue_shuffled_together_group)
    SelectableMediaList(
        "queue",
        entries,
        if (filtering) matches.map { it.value } else entries.filterNot { actions.groups.hides(it) },
        { it.item.item },
        queueing = false,
        downloadAudioOnly = true,
        hoisted = actions.selection,
        extra = { chosen -> queueBulkActions(actions.changes, chosen.map { it.item.item.id }, togetherTitle) },
    ) {
        if (!filtering) {
            ReorderableQueue(listState, actions)
        } else if (matches.isEmpty()) {
            NoFilterMatches(listFilter.query)
        } else {
            LazyColumn(Modifier.fillMaxSize().testTag(QUEUE_LIST_TAG)) {
                items(matches, key = { it.value.item.item.id.value }) { (index, entry) ->
                    QueueRow(entry, index, surface.snapshot, drag = null, actions = actions)
                }
            }
        }
    }
}

@Composable
private fun ReorderableQueue(listState: LazyListState, actions: QueueActions) {
    val surface = actions.surface
    val session = actions.dragSession
    val shownQueue = rememberShownQueue(surface.snapshot, surface.queue.name, session)
    val reorder = rememberQueueReorder(listState, session, shownQueue)
    val shown = shownQueue.value
    val entries = shown.entries
    CompositionLocalProvider(LocalLongPressHeldElsewhere provides { session.grip.held }) {
        WatchForOverlappingRows(listState)
        val dragging = session.dragging
        val collapsedIds = actions.groups.collapsedIds
        val blockCount = remember(entries) { entries.blocks().size }
        val timesLeft by rememberGroupTimesLeft(surface.timeLeft, entries, shown.currentIndex)
        val layout = remember(shown, collapsedIds, dragging, blockCount, timesLeft) {
            QueueLayout(shown, queueRows(entries, collapsedIds, dragging, shown.currentIndex), blockCount, timesLeft)
        }
        LogGroupPanels(layout, dragging)
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().testTag(QUEUE_LIST_TAG)) {
            item(key = QUEUE_TOP_KEY) { surface.top?.invoke() ?: Spacer(Modifier.height(0.dp)) }
            itemsWithGroupHeaders(layout, reorder, actions)
        }
    }
}

private fun queueBulkActions(changes: QueueChanges, ids: List<MediaItemId>, togetherTitle: String): List<BulkAction> {
    val names = ids.map { it.value }
    return listOfNotNull(
        BulkAction(R.string.queue_shuffle_together) { changes.shuffleTogether(ids, togetherTitle) }
            .takeIf { ids.size > 1 },
        BulkAction(R.string.queue_remove, confirm = R.plurals.queue_remove_confirm) {
            changes.make(QueueEdit.Remove(names))
        },
        BulkAction(R.string.queue_move_to_top) { changes.make(QueueEdit.MoveToEdge(names, top = true)) },
        BulkAction(R.string.queue_move_to_bottom) { changes.make(QueueEdit.MoveToEdge(names, top = false)) },
    )
}

@Composable
private fun ForgetTheFilterWhenTheQueueEmpties(empty: Boolean, listFilter: ListFilter) {
    var hadEntries by remember { mutableStateOf(false) }
    LaunchedEffect(empty) {
        if (!empty) {
            hadEntries = true
        } else if (hadEntries && listFilter.fieldShown) {
            Diag.log("filter", "queue emptied while filtered by \"${listFilter.query}\", clearing it")
            listFilter.query = ""
            listFilter.open = false
        }
    }
}

@Composable
private fun QueueHeader(
    container: AppContainer,
    actions: QueueActions,
    shuffles: QueueShuffles,
    onJump: () -> Unit,
    listFilter: ListFilter,
    filters: MutableState<ItemFilters>,
) {
    val surface = actions.surface
    val entries = surface.snapshot.entries
    val picks = actions.orderPicks
    val groups = actions.groups
    val groupIds = remember(entries) { entries.mapNotNullTo(linkedSetOf()) { it.group?.id } }
    val addedKnown = remember(entries) { entries.any { it.addedAt != null } }
    ActionsHeader(title = stringResource(R.string.queue_title)) {
        if (surface.phone != null) SendToButton(container.sendToTarget, container.targets, surface.plays)
        FilterToggle(listFilter, entries.size)
        SortControl(
            options = MediaSort.offered(addedKnown),
            current = MediaSort.AS_LISTED,
            label = { it.labelRes },
            onSelect = { order -> if (surface.snapshot.upNext.size > 1) actions.changes.sort(order, null) },
            filters = filters.value,
            onFilters = { filters.value = it },
        )
        if (surface.plays) JumpToPlayingButton(onJump)
        if (groupIds.isNotEmpty()) {
            CollapseAllButton(groupIds.all(groups::isCollapsed)) { groups.toggleAll(groupIds) }
        }
        if (surface.phone != null) {
            SwitchListeningButton("queue header")
            ExploreToggle("queue header")
        }
        shuffles.upNextOrNull?.let { QueueShuffleButton(it, shuffles.groupsOrNull) }
        if (entries.size > 1 && !picks.active) {
            PutInOrderButton {
                actions.selection.clear("put in order started")
                picks.begin(emptyList(), "the header button")
            }
        }
        if (entries.isNotEmpty()) ClearAllButton(entries.size) { actions.changes.make(QueueEdit.Clear) }
    }
}

@Composable
private fun ClearAllButton(count: Int, onClear: () -> Unit) {
    val confirm = rememberHoldToConfirmAsk()
    val texts = destructiveTexts(R.plurals.queue_clear_confirm, count, R.string.queue_clear_all)
    TextButton(onClick = { confirm(texts, onClear) }, contentPadding = ClearAllPadding) {
        Text(stringResource(R.string.queue_clear_all))
    }
}

private val ClearAllPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
private const val QUEUE_TOP_KEY = "queue-top"
const val QUEUE_LIST_TAG = "queue-list"
