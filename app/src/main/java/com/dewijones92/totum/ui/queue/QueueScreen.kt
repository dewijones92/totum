package com.dewijones92.totum.ui.queue

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.torrent.extraDetailsOf
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.ItemFilters
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.searchableText
import com.dewijones92.totum.domain.unavailableOfflineNow
import com.dewijones92.totum.queue.GroupDestination
import com.dewijones92.totum.queue.GroupDownload
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.blocks
import com.dewijones92.totum.queue.moveAll
import com.dewijones92.totum.queue.moveGroup
import com.dewijones92.totum.queue.removeAll
import com.dewijones92.totum.queue.shuffleAndPlayGroup
import com.dewijones92.totum.queue.shuffleGroup
import com.dewijones92.totum.queue.shuffleTogether
import com.dewijones92.totum.stats.UseKind
import com.dewijones92.totum.ui.common.ActionsHeader
import com.dewijones92.totum.ui.common.BulkAction
import com.dewijones92.totum.ui.common.CountRecompositions
import com.dewijones92.totum.ui.common.EmptyState
import com.dewijones92.totum.ui.common.EqualiserSize
import com.dewijones92.totum.ui.common.ExploreToggle
import com.dewijones92.totum.ui.common.FilterField
import com.dewijones92.totum.ui.common.FilterToggle
import com.dewijones92.totum.ui.common.ListFilter
import com.dewijones92.totum.ui.common.LocalDownloadStates
import com.dewijones92.totum.ui.common.LocalItemActions
import com.dewijones92.totum.ui.common.LocalLongPressHeldElsewhere
import com.dewijones92.totum.ui.common.LocalRowSelection
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.MediaSort
import com.dewijones92.totum.ui.common.NoFilterMatches
import com.dewijones92.totum.ui.common.PlayingEqualiser
import com.dewijones92.totum.ui.common.SelectableMediaList
import com.dewijones92.totum.ui.common.Selection
import com.dewijones92.totum.ui.common.ShuffleAsk
import com.dewijones92.totum.ui.common.SortControl
import com.dewijones92.totum.ui.common.SwitchListeningButton
import com.dewijones92.totum.ui.common.downloadStateOf
import com.dewijones92.totum.ui.common.filter
import com.dewijones92.totum.ui.common.filteredByItems
import com.dewijones92.totum.ui.common.rememberField
import com.dewijones92.totum.ui.common.rememberItemFilters
import com.dewijones92.totum.ui.common.rememberListFilter
import com.dewijones92.totum.ui.common.rememberSelection
import com.dewijones92.totum.ui.common.rememberShuffleAsk
import com.dewijones92.totum.ui.common.rememberSnackbarOffers
import com.dewijones92.totum.ui.common.rowFacts
import com.dewijones92.totum.ui.common.scrollsAway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState

/**
 * The queue: what is playing now and what follows, for both pillars at once.
 *
 * Entries that arrived together (a "Play all") share a [com.dewijones92.totum.data.queue.QueueGroup]
 * tag, and a header is drawn over each **contiguous run** of the same tag with a
 * one-tap "remove these". Because grouping is drawn from runs rather than stored as
 * structure, dragging an entry out simply splits the run — nothing to repair.
 */
@Composable
internal fun PhoneQueue(container: AppContainer, modifier: Modifier = Modifier) {
    val queue = container.playbackQueue
    val snapshot by queue.state.collectAsStateWithLifecycle()
    CountRecompositions("queue")
    val downloads = LocalDownloadStates.current
    val isPlaying = container.playbackController.rememberField { it?.isPlaying == true }
    val progress = container.playbackController.rememberField { it?.progress }
    val entries = snapshot.entries
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    // Hoisted so the header's jump button and the drag reorder act on the same list state.
    val listState = rememberLazyListState()
    val listFilter = rememberListFilter("queue")
    ForgetTheFilterWhenTheQueueEmpties(entries.isEmpty(), listFilter)
    val ask = rememberShuffleAsk(container.appPreferences)
    val onClear = rememberClearQueue(queue, entries.size)
    val sortWithUndo = rememberSortWithUndo(queue, snackbar, scope)
    val queueFilters = rememberItemFilters("queue")
    // Survives rotation and process death: a collapsed 24-episode season staying
    // collapsed is the entire point, and re-expanding on every return would undo it.
    var collapsedGroups by rememberSaveable { mutableStateOf(emptySet<String>()) }
    val groupIds = remember(entries) { entries.mapNotNullTo(linkedSetOf()) { it.group?.id } }
    val jump = rememberJumpToPlaying(listState, snapshot, collapsedGroups) { collapsedGroups = it }
    val selection = rememberSelection("queue")
    val ordering = rememberPhoneOrdering(queue, snackbar, scope, entries)
    val picks = ordering.picks

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            QueueHeader(
                entries.size,
                onClear = onClear,
                onPutInOrder = {
                    selection.clear("put in order started")
                    picks.begin(emptyList(), "the header button")
                }.takeIf { entries.size > 1 && !picks.active },
                listFilter = listFilter,
                onShuffle = shuffleUpNextOrNull(container, snapshot.upNext, ask),
                onShuffleGroups = shuffleGroupsOrNull(container, snapshot.upNext, ask),
                onJump = jump.takeIf { snapshot.currentIndex in entries.indices },
                groups = groupIds to collapsedGroups,
                onCollapseAll = { collapsedGroups = collapseAllLogged(groupIds, collapsedGroups) },
                onSort = { order: MediaSort -> sortWithUndo(order, null) }.takeIf { snapshot.upNext.size > 1 },
                filters = queueFilters,
                sendTo = {
                    SendToButton(container.sendToTarget, container.targets, snapshot.currentIndex in entries.indices)
                },
            )
            if (picks.active) PutInOrderBar(picks, ordering.onDone)
            if (entries.isEmpty()) {
                EmptyQueue()
            } else {
                QueueOfflineSummary(container, entries, downloads, queueFilters, Modifier.scrollsAway())
                val actions = rememberQueueActions(
                    container = container,
                    queue = queue,
                    snackbar = snackbar,
                    scope = scope,
                    collapsedGroups = collapsedGroups,
                    onCollapsedChange = { collapsedGroups = it },
                    ask = ask,
                    sortWithUndo = sortWithUndo,
                    selection = selection,
                    orderPicks = picks,
                )
                val reorder = rememberQueueReorder(listState, queue, actions.dragSession) { snapshot }
                FilterableQueue(
                    listFilter, entries, container, snapshot.currentIndex, isPlaying, progress, listState,
                    reorder, actions, queueFilters.value,
                )
            }
        }
        SnackbarHost(hostState = snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

private fun QueueActions.forGroup(id: String) = GroupHeaderActions(
    onToggle = { groups.toggle(id) },
    onRemove = { onRemoveGroup(id) },
    onMove = { onMoveGroup(id, it) },
    onShuffle = { onShuffleGroup(id) },
    onShuffleAndPlay = { onShuffleAndPlayGroup(id) },
    onSetDownload = { onSetGroupDownload(id, it) },
    onPullNew = if (id.startsWith("shuffle:")) { { onPullNew(id) } } else null,
    onSort = { onSortGroup(id, it) },
    onSelect = { selection.selectAll(groupIdsOf(id)) },
    onStartAgain = { onStartGroupAgain(id) },
    onPickDownloads = { onPickGroupDownloads(id) },
    homeAhead = homeAheadOf(id),
    onKeepAtHome = onKeepAtHome?.let { keep -> { count -> keep(id, count) } },
    onShare = onShareGroup?.let { share -> { share(id) } },
    onSendToPhone = onSendGroupToPhone?.let { send -> { send(id) } },
    onTune = onTune.takeIf { id == liveRadioGroup },
)

/** The row actions, built once per change of their inputs rather than inline in the screen body. */
@Composable
private fun rememberQueueActions(
    container: AppContainer,
    queue: PlaybackQueue,
    snackbar: SnackbarHostState,
    scope: CoroutineScope,
    collapsedGroups: Set<String>,
    onCollapsedChange: (Set<String>) -> Unit,
    ask: ShuffleAsk,
    sortWithUndo: (MediaSort, String?) -> Unit,
    selection: Selection,
    orderPicks: OrderPicks,
): QueueActions {
    val dragSession = rememberQueueDragSession()
    val context = LocalContext.current
    val onRemove = rememberQueueRemoveWithUndo(queue, rememberSnackbarOffers(snackbar, scope))
    val onPlayingAfterThis = rememberPlayingAfterThisOnPhone(queue, rememberSnackbarOffers(snackbar, scope))
    val groupChoices by container.groupDownloads.choices.collectAsStateWithLifecycle()
    val homeAhead by container.homeAhead.keep.collectAsStateWithLifecycle()
    val liveRadio by container.musicRadio.liveGroupId.collectAsStateWithLifecycle()
    val startAgain = rememberStartGroupAgain(queue, snackbar, scope)
    val itemActions = LocalItemActions.current
    return QueueActions(
        onPlay = { index, id -> queue.jumpTo(index, expected = id) },
        onPlayInstead = { entry -> scope.launch { queue.playInsteadOfCurrent(entry) } },
        onPlayingAfterThis = onPlayingAfterThis,
        onRemove = onRemove,
        onRemoveGroup = queue::removeGroup,
        onMoveGroup = queue::moveGroup,
        onShuffleGroup = { id ->
            ask { startAtRandom ->
                queue.shuffleGroup(id)
                container.statsLog.use(UseKind.SHUFFLE, "inside a group")
                val after = queue.state.value.let { it.entries.drop((it.currentIndex + 1).coerceAtLeast(0)) }
                val members = after.filter { it.group?.id == id }.map { it.item.item }
                container.randomStarts.assign(members, "group $id", startAtRandom)
            }
        },
        groupDownloading = { groupChoices[it] == GroupDownload.YES },
        homeAheadOf = { homeAhead[it] },
        liveRadioGroup = liveRadio,
        onTune = rememberTuneAsk(container),
        onKeepAtHome = if (container.homeDownloads.available) {
            { id, count -> container.homeAhead.choose(id, count, "the group's menu") }
        } else {
            null
        },
        onSetGroupDownload = { id, on ->
            container.groupDownloads.choose(id, if (on) GroupDownload.YES else GroupDownload.NO, "the group's menu")
        },
        onShuffleAndPlayGroup = { id ->
            ask { startAtRandom ->
                queue.shuffleAndPlayGroup(id) { members ->
                    container.randomStarts.assign(members.map { it.item.item }, "group $id", startAtRandom)
                }
                container.statsLog.use(UseKind.SHUFFLE, "shuffle and play a group")
            }
        },
        onPullNew = { id -> scope.launch { snackbar.showSnackbar(pulled(context, container, id)) } },
        onSortGroup = { id, order -> sortWithUndo(order, id) },
        dragSession = dragSession,
        onMove = queue::move,
        // A manual retry: the queue fetches audio by itself, but a failed
        // or skipped fetch otherwise leaves no way to ask again.
        onDownload = { item -> container.downloadChooser.request(item) },
        onDownloadVideo = { item -> container.downloadChooser.request(item, videoOnly = true) },
        groups = GroupCollapse(
            collapsedIds = collapsedGroups,
            onChange = onCollapsedChange,
        ),
        onDeleteDownload = { id -> scope.launch { container.downloadManager.deleteSoon(id) } },
        selection = selection,
        orderPicks = orderPicks,
        onStartGroupAgain = startAgain,
        groupIdsOf = { id -> queue.idsIn(id) },
        onShareGroup = itemActions?.let { actions -> { id -> shareGroup(actions, queue, id) } },
        onSendGroupToPhone = itemActions?.let { actions -> { id -> sendGroupToPhone(actions, queue, id) } },
        onPickGroupDownloads = { id ->
            val members = queue.state.value.entries.filter { it.group?.id == id }
            val items = members.map { it.item }
            val extras = container.torrentsSeen?.records?.value.orEmpty().extraDetailsOf(items)
            container.episodeDownloads.ask(members.firstOrNull()?.group?.title ?: id, items, extras)
        },
    )
}

/** What a queue row can do — bundled so the row builder isn't a wall of lambdas. */
private data class QueueActions(
    val onPlay: (Int, MediaItemId) -> Unit,
    val onPlayInstead: (QueueEntry) -> Unit,
    val onPlayingAfterThis: (MediaItem) -> Unit,
    /** Removal hands over the entry, because the snackbar's Undo needs to put it back. */
    val onRemove: (QueueEntry) -> Unit,
    val onRemoveGroup: (String) -> Unit,
    val onMoveGroup: (String, GroupDestination) -> Unit,
    val onShuffleGroup: (String) -> Unit,
    val onShuffleAndPlayGroup: (String) -> Unit,
    val groupDownloading: (String) -> Boolean,
    val onSetGroupDownload: (String, Boolean) -> Unit,
    val onPullNew: (String) -> Unit,
    val onSortGroup: (String, MediaSort) -> Unit,
    val dragSession: QueueDragSession,
    val onMove: (Int, Int) -> Unit,
    val onDownload: (MediaItem) -> Unit,
    val onDownloadVideo: (MediaItem) -> Unit,
    val onDeleteDownload: (MediaItemId) -> Unit,
    /** Which group runs are folded away. Here because it travels with the rows, like the rest. */
    val groups: GroupCollapse,
    val selection: Selection,
    val orderPicks: OrderPicks,
    val onStartGroupAgain: (String) -> Unit,
    val groupIdsOf: (String) -> List<String>,
    val onPickGroupDownloads: (String) -> Unit,
    val homeAheadOf: (String) -> Int? = { null },
    val onKeepAtHome: ((String, Int?) -> Unit)? = null,
    val onShareGroup: ((String) -> Unit)? = null,
    val onSendGroupToPhone: ((String) -> Unit)? = null,
    val liveRadioGroup: String? = null,
    val onTune: (() -> Unit)? = null,
)

/**
 * Which group runs are folded away, and how to fold another.
 *
 * One type rather than a set plus a lambda: they are meaningless apart, and passing them
 * separately pushed the row emitter past its parameter limit — which is the limit doing its job.
 */
private data class GroupCollapse(
    val collapsedIds: Set<String>,
    private val onChange: (Set<String>) -> Unit,
) {
    fun isCollapsed(id: String): Boolean = id in collapsedIds

    fun hides(entry: QueueEntry): Boolean = entry.group?.let { isCollapsed(it.id) } == true

    fun toggle(id: String) {
        val collapsing = id !in collapsedIds
        Diag.log(
            "queue",
            "${if (collapsing) "collapsed" else "expanded"} group $id (${collapsedIds.size} collapsed before)"
        )
        onChange(if (collapsing) collapsedIds + id else collapsedIds - id)
    }
}

/** Where the cursor is and how far through that item playback has got. */
private data class NowPlaying(
    val index: Int,
    val progress: State<Float?>,
    val isPlaying: State<Boolean>,
    val startingId: MediaItemId? = null,
)

/**
 * What a queue row needs to know about whether it can actually be played.
 *
 * The two travel together everywhere — a download state means something different with no network
 * behind it — so they are one parameter rather than two that could be passed inconsistently.
 *
 * [offline] follows the network as it changes (`AppContainer.offlineChanges`): rows read their download
 * state on their own, so nothing else would make them notice the network going.
 */
private data class QueueAvailability(val offline: Boolean)

private fun androidx.compose.foundation.lazy.LazyListScope.itemsWithGroupHeaders(
    layout: QueueLayout,
    nowPlaying: NowPlaying,
    availability: QueueAvailability,
    reorder: ReorderableLazyListState,
    actions: QueueActions,
) {
    val session = actions.dragSession
    val entries = layout.entries
    items(layout.rows, key = { it.key }, contentType = { it::class.simpleName }) { row ->
        when (row) {
            is QueueRowSpec.GroupHeading -> GroupHeadingRow(row, layout, nowPlaying, reorder, actions)
            is QueueRowSpec.UngroupedHeading -> UngroupedHeader(
                row.runSize,
                nowPlaying.index in row.index until row.index + row.runSize,
                nowPlaying.isPlaying.value,
            )
            is QueueRowSpec.Entry -> ReorderableItem(
                reorder,
                row.key,
                animateItemModifier = if (session.dragging) Modifier.animateItem() else Modifier,
            ) { dragging ->
                QueueRow(
                    entries[row.index],
                    row.index,
                    entries,
                    nowPlaying,
                    availability,
                    QueueRowDrag(this, dragging, row.key, session),
                    actions,
                    layout.places[row.key],
                )
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.lazy.LazyItemScope.GroupHeadingRow(
    row: QueueRowSpec.GroupHeading,
    layout: QueueLayout,
    nowPlaying: NowPlaying,
    reorder: ReorderableLazyListState,
    actions: QueueActions,
) {
    val entries = layout.entries
    val group = row.group
    val session = actions.dragSession
    val header: @Composable (QueueRowDrag?) -> Unit = { drag ->
        GroupHeader(
            model = GroupHeaderModel(
                groupId = group.id,
                isFirstRun = row.isFirstRun,
                title = group.title,
                count = row.groupSize,
                hidden = layout.hidden[group.id] ?: 0,
                collapsed = actions.groups.isCollapsed(group.id),
                containsNowPlaying = entries.getOrNull(nowPlaying.index)?.group?.id == group.id,
                playing = nowPlaying.isPlaying.value,
                draggable = row.isFirstRun && layout.blockCount > 1,
                downloading = actions.groupDownloading(group.id),
                timeLeft = layout.timesLeft[group.id],
                liveRadio = actions.liveRadioGroup == group.id,
            ),
            actions = actions.forGroup(group.id),
            drag = drag,
            closesThePanel = layout.places[row.key]?.last != false,
        )
    }
    if (row.isFirstRun) {
        ReorderableItem(
            reorder,
            row.key,
            enabled = session.draggingGroup,
            animateItemModifier = if (session.dragging) Modifier.animateItem() else Modifier,
        ) { dragging ->
            header(QueueRowDrag(this, dragging, row.key, session))
        }
    } else {
        header(null)
    }
}

@Composable
private fun FilterableQueue(
    listFilter: ListFilter,
    entries: List<QueueEntry>,
    container: AppContainer,
    currentIndex: Int,
    isPlaying: State<Boolean>,
    progress: State<Float?>,
    listState: LazyListState,
    reorder: ReorderableLazyListState,
    actions: QueueActions,
    filters: ItemFilters = ItemFilters(),
) {
    val indexed = remember(entries) { entries.withIndex().toList() }
    val matches = listFilter.filter(
        indexed.filteredByItems(filters, playable = { it.value.item }) { it.value.item.item },
        { it.value.item.item.searchableText }
    )
    val filtering = listFilter.filtering || filters.isActive
    val offline by remember(container) { container.offlineChanges }.collectAsStateWithLifecycle(container.isOffline())
    val availability = QueueAvailability(offline)
    val starting by container.playbackQueue.starting.collectAsStateWithLifecycle()
    val nowPlaying = NowPlaying(currentIndex, progress, isPlaying, starting?.id)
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
        extra = { chosen -> queueBulkActions(container.playbackQueue, chosen.map { it.item.item.id }, togetherTitle) },
    ) {
        if (!filtering) {
            CompositionLocalProvider(
                LocalLongPressHeldElsewhere provides { actions.dragSession.grip.held },
            ) {
                WatchForOverlappingRows(listState)
                val dragging = actions.dragSession.dragging
                val collapsedIds = actions.groups.collapsedIds
                val blockCount = remember(entries) { entries.blocks().size }
                val timesLeft by rememberGroupTimesLeft(container, entries, currentIndex)
                val layout = remember(entries, collapsedIds, dragging, blockCount, currentIndex, timesLeft) {
                    QueueLayout(
                        entries,
                        queueRows(entries, collapsedIds, dragging, currentIndex),
                        blockCount,
                        timesLeft,
                        currentIndex,
                    )
                }
                LogGroupPanels(layout, dragging)
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize().testTag(QUEUE_LIST_TAG)) {
                    item(key = QUEUE_TOP_KEY) { Spacer(Modifier.height(0.dp)) }
                    itemsWithGroupHeaders(
                        layout = layout,
                        availability = availability,
                        nowPlaying = nowPlaying,
                        reorder = reorder,
                        actions = actions,
                    )
                }
            }
        } else if (matches.isEmpty()) {
            NoFilterMatches(listFilter.query)
        } else {
            LazyColumn(Modifier.fillMaxSize().testTag(QUEUE_LIST_TAG)) {
                items(matches, key = { it.value.item.item.id.value }) { (index, entry) ->
                    QueueRow(entry, index, entries, nowPlaying, availability, drag = null, actions = actions)
                }
            }
        }
    }
}

private fun queueBulkActions(queue: PlaybackQueue, ids: List<MediaItemId>, togetherTitle: String): List<BulkAction> =
    listOfNotNull(
        BulkAction(R.string.queue_shuffle_together) { queue.shuffleTogether(ids.toSet(), togetherTitle) }
            .takeIf { ids.size > 1 },
        BulkAction(R.string.queue_remove, confirm = R.plurals.queue_remove_confirm) { queue.removeAll(ids.toSet()) },
        BulkAction(R.string.queue_move_to_top) { queue.moveAll(ids, toTop = true) },
        BulkAction(R.string.queue_move_to_bottom) { queue.moveAll(ids, toTop = false) },
    )

@Composable
private fun QueueRow(
    entry: QueueEntry,
    index: Int,
    entries: List<QueueEntry>,
    nowPlaying: NowPlaying,
    availability: QueueAvailability,
    drag: QueueRowDrag?,
    actions: QueueActions,
    place: GroupPlace? = null,
) {
    val selection = LocalRowSelection.current
    CompositionLocalProvider(LocalRowSelection provides if (actions.orderPicks.active) null else selection) {
        QueueRowBody(entry, index, entries, nowPlaying, availability, drag, actions, place)
    }
}

@Composable
private fun QueueRowBody(
    entry: QueueEntry,
    index: Int,
    entries: List<QueueEntry>,
    nowPlaying: NowPlaying,
    availability: QueueAvailability,
    drag: QueueRowDrag?,
    actions: QueueActions,
    place: GroupPlace?,
) {
    val media = entry.item.item
    val picks = actions.orderPicks
    val numbering = picks.active
    val numberChoice = picks.numberChoiceFor(media.id.value, "row #$index")
    Column(Modifier.groupPanel(place.takeUnless { drag?.isDragging == true })) {
        if (index == nowPlaying.index) {
            NowPlayingLabel(
                nowPlaying.progress,
                nowPlaying.isPlaying.value,
                place,
                folded = place != null && collapsedGroupOf(entry, actions.groups::isCollapsed) != null,
            )
        }
        val downloadState = downloadStateOf(media.id)
        MediaItemRow(
            item = media,
            // Says why a row will be passed over, rather than leaving it to be discovered.
            // It REPLACES the facts rather than joining them: "this will be skipped" is the
            // only thing worth reading on a row you cannot play.
            subtitleLines = when {
                nowPlaying.startingId == media.id -> listOf(stringResource(R.string.starting_play))
                entry.item.unavailableOfflineNow(downloadState, availability.offline) ->
                    listOf(stringResource(R.string.queue_unavailable_offline))
                else -> rowFacts(media, entry.item.pillar)
            }.namingTheGroup(entry, place),
            // The reorder translation goes on the OUTER element, or a dragged row slides inside a box
            // that stays put — which is what "I can't drag any more" looked like on the phone (cbf9916).
            modifier = Modifier.graphicsLayer {
                val lifted = drag?.isDragging == true
                shadowElevation = if (lifted) DRAG_ELEVATION else 0f
                scaleX = if (lifted) DRAG_SCALE else 1f
                scaleY = scaleX
            }.cardOnPanel(place).saysItsGroup(entry.group?.title.takeIf { place != null }),
            downloadState = downloadState,
            pillar = entry.item.pillar,
            onPlay = { if (numbering) picks.toggle(media.id.value) else actions.onPlay(index, media.id) },
            thumbnailOverlay = picks.numberOf(media.id.value)?.let { n -> { OrderBadge(n) } },
            onLongPress = numberChoice?.onLongPress,
            onLongPressLabel = numberChoice?.label,
            onPutInOrderFromHere = {
                actions.selection.clear("put in order started")
                picks.begin(listOf(media.id.value), "the menu of row #$index")
            }.takeUnless { numbering },
            onDownload = { actions.onDownload(media) },
            onDeleteDownload = { actions.onDeleteDownload(media.id) },
            onRemoveFromQueue = { actions.onRemove(entry) },
            onPlayInsteadOfCurrent = { actions.onPlayInstead(entry) }
                .takeIf { nowPlaying.index >= 0 && index != nowPlaying.index },
            onPlayingAfterThis = { actions.onPlayingAfterThis(media) }
                .takeIf { nowPlaying.index >= 0 && index != nowPlaying.index },
            onAddToQueue = null,
            onDownloadVideo = { actions.onDownloadVideo(media) },
            onMoveToTop = { actions.onMove(index, 0) }.takeIf { index > 0 },
            onMoveToBottom = { actions.onMove(index, entries.lastIndex) }
                .takeIf { index < entries.lastIndex },
            trailing = if (numbering) {
                {}
            } else {
                drag?.let { row ->
                    {
                        QueueDragHandle(
                            row,
                            stringResource(R.string.queue_reorder),
                            Modifier.testTag(queueRowGripTag(media.id.value)),
                        )
                    }
                }
            },
        )
    }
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
    count: Int,
    onClear: () -> Unit,
    listFilter: ListFilter,
    onPutInOrder: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    onShuffleGroups: (() -> Unit)? = null,
    onJump: (() -> Unit)? = null,
    groups: Pair<Set<String>, Set<String>> = emptySet<String>() to emptySet(),
    onCollapseAll: () -> Unit = {},
    onSort: ((MediaSort) -> Unit)? = null,
    filters: MutableState<ItemFilters>? = null,
    sendTo: @Composable () -> Unit = {},
) {
    ActionsHeader(title = stringResource(R.string.queue_title)) {
        sendTo()
        FilterToggle(listFilter, count)
        if (onSort != null || filters != null) {
            SortControl(
                options = MediaSort.offered(addedKnown = true),
                current = MediaSort.AS_LISTED,
                label = { it.labelRes },
                onSelect = { order -> onSort?.invoke(order) },
                filters = filters?.value,
                onFilters = filters?.let { state -> { state.value = it } },
            )
        }
        onJump?.let { JumpToPlayingButton(it) }
        if (groups.first.isNotEmpty()) CollapseAllButton(groups.first.all { it in groups.second }, onCollapseAll)
        SwitchListeningButton("queue header")
        ExploreToggle("queue header")
        onShuffle?.let { QueueShuffleButton(it, onShuffleGroups) }
        onPutInOrder?.let { PutInOrderButton(it) }
        if (count > 0) {
            TextButton(onClick = onClear, contentPadding = ClearAllPadding) {
                Text(stringResource(R.string.queue_clear_all))
            }
        }
    }
}

@Composable
private fun EmptyQueue() = EmptyState(
    icon = Icons.AutoMirrored.Filled.QueueMusic,
    headline = stringResource(R.string.queue_empty_headline),
    supportingText = stringResource(R.string.queue_empty),
)

/**
 * Marks the entry the cursor is on — the playing item is a queue member, not a separate box,
 * which is why this stays a label in place rather than a now-playing card above the list.
 *
 * The label alone was easy to miss in a long queue, so it now carries a brand-tinted bar and
 * the item's progress. The progress line is what makes the tab feel like a player surface
 * rather than a list that happens to have one row highlighted.
 */
@Composable
internal fun NowPlayingLabel(
    progressState: State<Float?>,
    isPlaying: Boolean,
    place: GroupPlace? = null,
    folded: Boolean = false,
) {
    val progress = progressState.value
    val ink = if (place?.holdsPlaying == true) groupInk(holdsPlaying = true) else MaterialTheme.colorScheme.primary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp),
    ) {
        // Dancing bars rather than a static bar: in a long queue you want to spot the item
        // making sound *now*, and motion says that in a way no glyph does. It also
        // distinguishes playing from paused without needing a second symbol.
        PlayingEqualiser(
            playing = isPlaying,
            color = ink,
            modifier = Modifier.size(EqualiserSize),
        )
        Text(
            text = stringResource(if (folded) R.string.queue_now_playing_from_group else R.string.queue_now_playing),
            style = MaterialTheme.typography.labelMedium,
            color = ink,
            modifier = Modifier.padding(start = 8.dp),
        )
        progress?.let {
            LinearProgressIndicator(
                progress = { it },
                modifier = Modifier
                    .padding(start = 12.dp)
                    .weight(1f)
                    .height(PROGRESS_HEIGHT),
                color = ink,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

private val PROGRESS_HEIGHT = 2.dp
private val ClearAllPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
private const val DRAG_ELEVATION = 12f
private const val QUEUE_TOP_KEY = "queue-top"
const val QUEUE_LIST_TAG = "queue-list"
private const val DRAG_SCALE = 1.02f

private suspend fun pulled(context: Context, container: AppContainer, groupId: String): String {
    val resources = context.resources
    val report = container.newUploads.check("the group's menu", onlyGroup = groupId)
    return when {
        report.added > 0 -> resources.getQuantityString(R.plurals.queue_pulled_new, report.added, report.added)
        report.unwatched.isNotEmpty() -> resources.getString(R.string.queue_pull_unwatched)
        report.failed.isNotEmpty() -> resources.getString(R.string.queue_pull_failed, report.failed.joinToString())
        else -> resources.getString(R.string.queue_pull_nothing)
    }
}
