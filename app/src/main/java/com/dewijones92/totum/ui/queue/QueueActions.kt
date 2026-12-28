package com.dewijones92.totum.ui.queue

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.rememberCoroutineScope
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.blocks
import com.dewijones92.totum.data.queue.groupedBlockCount
import com.dewijones92.totum.data.torrent.extraDetailsOf
import com.dewijones92.totum.data.torrent.hasAudioOnlyFetch
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.canBeDownloaded
import com.dewijones92.totum.stats.UseKind
import com.dewijones92.totum.ui.common.LocalItemActions
import com.dewijones92.totum.ui.common.Selection
import com.dewijones92.totum.ui.common.ShuffleAsk
import kotlinx.coroutines.launch

internal data class QueueActions(
    val surface: QueueSurface,
    val changes: QueueChanges,
    val dragSession: QueueDragSession,
    val groups: GroupCollapse,
    val selection: Selection,
    val orderPicks: OrderPicks,
    val onDownload: (MediaItem) -> Unit,
    val onDownloadVideo: (MediaItem) -> Unit,
    val onDeleteDownload: (MediaItemId) -> Unit,
    val forGroup: (String) -> GroupHeaderActions,
)

@Stable
internal class GroupCollapse(private val folded: MutableState<Set<String>>, private val place: QueuePlace) {
    val collapsedIds: Set<String> get() = folded.value

    fun isCollapsed(id: String): Boolean = id in collapsedIds

    fun hides(entry: QueueEntry): Boolean = entry.group?.let { isCollapsed(it.id) } == true

    fun toggle(id: String) {
        val collapsing = id !in collapsedIds
        place.folding { it == id }
        Diag.log(
            "queue",
            "${if (collapsing) "collapsed" else "expanded"} group $id (${collapsedIds.size} collapsed before)"
        )
        folded.value = if (collapsing) collapsedIds + id else collapsedIds - id
    }

    fun toggleAll(ids: Set<String>) {
        place.folding { it in ids }
        folded.value = collapseAllLogged(ids, collapsedIds)
    }
}

internal class QueueShuffles(
    private val container: AppContainer,
    private val surface: QueueSurface,
    private val changes: QueueChanges,
    private val ask: ShuffleAsk,
) {
    private val upNext get() = surface.snapshot.upNext

    val upNextOrNull: (() -> Unit)?
        get() = asking("up next", { it.upNext }, QueueEdit::ShuffleUpNext).takeIf { upNext.size > 1 }

    val groupsOrNull: (() -> Unit)?
        get() = asking("group order", { it.upNext }, QueueEdit::ShuffleGroupOrder)
            .takeIf { upNext.groupedBlockCount() > 0 && upNext.blocks().size > 1 }

    fun inside(groupId: String): () -> Unit =
        asking("inside a group", { it.upNext.within(groupId) }) { QueueEdit.ShuffleGroup(groupId, it) }

    fun andPlay(groupId: String): () -> Unit =
        asking("shuffle and play a group", { it.entries.within(groupId) }) {
            QueueEdit.ShuffleAndPlayGroup(groupId, it)
        }

    private fun asking(
        what: String,
        shuffled: (QueueSnapshot) -> List<QueueEntry>,
        edit: (Long) -> QueueEdit,
    ): () -> Unit = {
        ask { startAtRandom ->
            val made = changes.shuffle(edit) { after ->
                surface.phone?.onShuffled?.invoke(shuffled(after), what, startAtRandom)
            }
            if (made != null) container.statsLog.use(UseKind.SHUFFLE, what)
        }
    }

    private fun List<QueueEntry>.within(groupId: String) = filter { it.group?.id == groupId }
}

@Composable
internal fun rememberQueueActions(
    container: AppContainer,
    surface: QueueSurface,
    changes: QueueChanges,
    dragSession: QueueDragSession,
    groups: GroupCollapse,
    shuffles: QueueShuffles,
    selection: Selection,
    orderPicks: OrderPicks,
): QueueActions {
    val scope = rememberCoroutineScope()
    val startAgain = rememberStartGroupAgain(changes)
    val itemActions = LocalItemActions.current
    val phone = surface.phone
    return QueueActions(
        surface = surface,
        changes = changes,
        dragSession = dragSession,
        groups = groups,
        selection = selection,
        orderPicks = orderPicks,
        onDownload = { item -> container.downloadChooser.request(item) },
        onDownloadVideo = { item -> container.downloadChooser.request(item, videoOnly = true) },
        onDeleteDownload = { id -> scope.launch { container.downloadManager.deleteSoon(id) } },
        forGroup = { id ->
            GroupHeaderActions(
                onToggle = { groups.toggle(id) },
                onRemove = { changes.make(QueueEdit.RemoveGroup(id)) },
                onMove = { changes.make(QueueEdit.MoveGroupTo(id, it)) },
                onShuffle = shuffles.inside(id),
                onShuffleAndPlay = shuffles.andPlay(id),
                onSetDownload = phone?.takeIf { surface.snapshot.hasAudioOnlyFetchIn(id) }
                    ?.let { tools -> { on -> tools.onSetDownload(id, on) } },
                onPullNew = phone?.takeIf { id.startsWith("shuffle:") }
                    ?.let { tools -> { scope.launch { changes.say(tools.onPullNew(id)) } } },
                onSort = { changes.sort(it, id) },
                onSelect = { selection.selectAll(changes.queue.now().idsIn(id)) },
                onStartAgain = { startAgain(id) },
                onPickDownloads = { pickDownloads(container, changes.queue.now(), id) }
                    .takeIf { changes.queue.now().hasDownloadsIn(id) },
                homeAhead = phone?.homeAheadOf?.invoke(id),
                onKeepAtHome = phone?.onKeepAtHome?.let { keep -> { count -> keep(id, count) } },
                onShare = itemActions?.let { actions -> { changes.queue.now().giveGroup(id, actions::shareList) } },
                onSendToPhone = itemActions?.takeIf { phone != null }
                    ?.let { actions -> { changes.queue.now().giveGroup(id, actions::sendToPhone) } },
                onTune = phone?.onTune.takeIf { id == phone?.liveRadioGroup },
            )
        },
    )
}

/** The same actions, which leave the list where a person expects when the group they are in the middle of goes. */
internal fun QueueActions.keepingThePlace(place: QueuePlace): QueueActions = copy(
    forGroup = { id ->
        val group = forGroup(id)
        group.copy(
            onRemove = {
                place.leaving(id)
                group.onRemove()
            },
            onMove = { to ->
                place.leaving(id)
                group.onMove(to)
            },
        )
    },
)

private fun QueueSnapshot.hasAudioOnlyFetchIn(groupId: String) =
    entries.any { it.group?.id == groupId && it.item.hasAudioOnlyFetch }

private fun QueueSnapshot.hasDownloadsIn(groupId: String) =
    entries.any { it.group?.id == groupId && it.item.item.canBeDownloaded }

private fun pickDownloads(container: AppContainer, queue: QueueSnapshot, groupId: String) {
    val members = queue.entries.filter { it.group?.id == groupId && it.item.item.canBeDownloaded }
    val items = members.map { it.item }
    val extras = container.torrentsSeen?.records?.value.orEmpty().extraDetailsOf(items)
    container.episodeDownloads.ask(members.firstOrNull()?.group?.title ?: groupId, items, extras)
}
