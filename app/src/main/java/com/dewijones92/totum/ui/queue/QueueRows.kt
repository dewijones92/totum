package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.unavailableOfflineNow
import com.dewijones92.totum.ui.common.EqualiserSize
import com.dewijones92.totum.ui.common.HeldAtTheTop
import com.dewijones92.totum.ui.common.LocalItemActions
import com.dewijones92.totum.ui.common.LocalKeptOnlyThere
import com.dewijones92.totum.ui.common.LocalRowSelection
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.PlayingEqualiser
import com.dewijones92.totum.ui.common.RowGroup
import com.dewijones92.totum.ui.common.downloadStateOf
import com.dewijones92.totum.ui.common.rowFacts
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState

/** Every heading stays at the top while its own rows go by under it, and the next one pushes it away (ADR 325). */
internal fun LazyListScope.itemsWithGroupHeaders(
    layout: QueueLayout,
    reorder: ReorderableLazyListState,
    actions: QueueActions,
    place: QueuePlace,
) {
    val rows = layout.rows
    val headings = layout.headings
    entryRows(layout, 0, headings.firstOrNull() ?: rows.size, reorder, actions)
    headings.forEachIndexed { at, row ->
        val heading = rows[row]
        stickyHeader(key = heading.key, contentType = heading::class.simpleName) {
            val pinned by remember(place, layout, row) {
                derivedStateOf { layout.pinnedHeading(place.firstRow) == row }
            }
            when (heading) {
                is QueueRowSpec.GroupHeading -> GroupHeadingRow(heading, layout, reorder, actions, place, pinned)
                is QueueRowSpec.UngroupedHeading -> HeldAtTheTop(place.inList, heading.key, pinned) { short ->
                    UngroupedHeader(
                        heading.runSize,
                        layout.playingAt in heading.index until heading.index + heading.runSize,
                        actions.surface.underWay.value,
                        short,
                    )
                }
                is QueueRowSpec.Entry -> Unit
            }
        }
        entryRows(layout, row + 1, headings.getOrNull(at + 1) ?: rows.size, reorder, actions)
    }
}

private fun LazyListScope.entryRows(
    layout: QueueLayout,
    from: Int,
    until: Int,
    reorder: ReorderableLazyListState,
    actions: QueueActions,
) {
    if (until <= from) return
    val session = actions.dragSession
    items(until - from, key = { layout.rows[from + it].key }, contentType = { ENTRY_ROW }) { at ->
        val row = layout.rows[from + at]
        ReorderableItem(
            reorder,
            row.key,
            animateItemModifier = if (session.dragging) Modifier.animateItem() else Modifier,
        ) { dragging ->
            QueueRow(
                layout.entries[row.index],
                row.index,
                layout.queue,
                QueueRowDrag(this, dragging, row.key, session),
                actions,
                layout.places[row.key],
            )
        }
    }
}

@Composable
private fun LazyItemScope.GroupHeadingRow(
    row: QueueRowSpec.GroupHeading,
    layout: QueueLayout,
    reorder: ReorderableLazyListState,
    actions: QueueActions,
    place: QueuePlace,
    pinned: Boolean,
) {
    val group = row.group
    val session = actions.dragSession
    val phone = actions.surface.phone
    val header: @Composable (QueueRowDrag?) -> Unit = { drag ->
        val lifted = drag?.isDragging == true
        HeldAtTheTop(place.inList, row.key, pinned, lifted) { short ->
            GroupHeader(
                model = GroupHeaderModel(
                    groupId = group.id,
                    isFirstRun = row.isFirstRun,
                    title = group.title,
                    count = row.groupSize,
                    hidden = layout.hidden[group.id] ?: 0,
                    collapsed = actions.groups.isCollapsed(group.id),
                    containsNowPlaying = layout.queue.current?.group?.id == group.id,
                    playing = actions.surface.underWay.value,
                    // Picking a group up folds it, and with its rows gone the list would let go of the finger.
                    draggable = row.isFirstRun && layout.blockCount > 1 && (!pinned || lifted),
                    downloading = phone?.downloading?.invoke(group.id) == true,
                    timeLeft = layout.timesLeft[group.id],
                    liveRadio = phone?.liveRadioGroup == group.id,
                    topsUp = phone != null,
                    addedKnown = layout.addedKnown,
                    short = short,
                ),
                actions = actions.forGroup(group.id),
                drag = drag,
                closesThePanel = layout.places[row.key]?.last != false,
            )
        }
    }
    if (row.isFirstRun) {
        ReorderableItem(
            reorder,
            row.key,
            enabled = session.draggingGroup,
            animateItemModifier = if (session.dragging && !pinned) Modifier.animateItem() else Modifier,
        ) { dragging ->
            header(QueueRowDrag(this, dragging, row.key, session))
        }
    } else {
        header(null)
    }
}

@Composable
internal fun QueueRow(
    entry: QueueEntry,
    index: Int,
    queue: QueueSnapshot,
    drag: QueueRowDrag?,
    actions: QueueActions,
    place: GroupPlace? = null,
) {
    val selection = LocalRowSelection.current
    var menuAsked by remember(entry.group?.id) { mutableStateOf(false) }
    var menuOpen by remember(entry.group?.id) { mutableStateOf(false) }
    val inGroup = entry.group?.let { group ->
        RowGroup(group.title) {
            Diag.log("queue", "dewidebug the menu of group ${group.id} asked for from row #$index")
            menuAsked = true
            menuOpen = true
        }
    }
    CompositionLocalProvider(
        LocalRowSelection provides if (actions.orderPicks.active) null else selection,
        LocalKeptOnlyThere provides actions.surface.onlyThere,
    ) {
        Column(Modifier.groupPanel(place.takeUnless { drag?.isDragging == true })) {
            if (index == queue.currentIndex) {
                NowPlayingLabel(
                    actions.surface.progress,
                    actions.surface.isPlaying.value,
                    paused = !actions.surface.underWay.value && actions.surface.startingId != entry.item.item.id,
                    place = place,
                    folded = place != null && collapsedGroupOf(entry, actions.groups::isCollapsed) != null,
                )
            }
            Box {
                QueueMediaRow(entry, index, queue, drag, actions, place, inGroup)
                entry.group?.takeIf { menuAsked }?.let { group ->
                    GroupMenuOfRow(group, queue, actions.surface.phone, actions.forGroup, menuOpen) { menuOpen = false }
                }
            }
        }
    }
}

@Composable
private fun QueueMediaRow(
    entry: QueueEntry,
    index: Int,
    queue: QueueSnapshot,
    drag: QueueRowDrag?,
    actions: QueueActions,
    place: GroupPlace?,
    inGroup: RowGroup?,
) {
    val media = entry.item.item
    val id = media.id.value
    val surface = actions.surface
    val changes = actions.changes
    val picks = actions.orderPicks
    val numbering = picks.active
    val numberChoice = picks.numberChoiceFor(id, "row #$index")
    val besidePlaying = surface.plays && index != queue.currentIndex
    val downloadState = downloadStateOf(media.id)
    MediaItemRow(
        item = media,
        // It REPLACES the facts rather than joining them: "this will be skipped" is the
        // only thing worth reading on a row you cannot play.
        subtitleLines = when {
            surface.startingId == media.id -> listOf(stringResource(R.string.starting_play))
            entry.item.unavailableOfflineNow(downloadState, surface.phone?.offline == true) ->
                listOf(stringResource(R.string.queue_unavailable_offline))
            else -> rowFacts(media, entry.item.pillar) + surface.rowNotes(media.id)
        }.namingTheGroup(entry, place),
        // The reorder translation goes on the OUTER element, or a dragged row slides inside a box
        // that stays put — which is what "I can't drag any more" looked like on the phone (cbf9916).
        modifier = Modifier
            .lifted(drag?.isDragging == true)
            .cardOnPanel(place)
            .saysItsGroup(entry.group?.title.takeIf { place != null }),
        downloadState = downloadState,
        pillar = entry.item.pillar,
        onPlay = { surface.onPlay(index, media.id) },
        onTapInstead = { picks.toggle(id) }.takeIf { numbering },
        thumbnailOverlay = picks.numberOf(id)?.let { n -> { OrderBadge(n) } },
        onLongPress = numberChoice?.ask,
        onLongPressLabel = numberChoice?.label,
        onPutInOrderFromHere = {
            actions.selection.clear("put in order started")
            picks.begin(listOf(id), "the menu of row #$index")
        }.takeUnless { numbering },
        onPlayNext = playNextOf(surface, entry),
        onPeek = LocalItemActions.current.takeIf { surface.phone != null }?.let { all -> { all.peek(media) } },
        onDownload = { actions.onDownload(media) },
        onDeleteDownload = { actions.onDeleteDownload(media.id) },
        onRemoveFromQueue = { changes.remove(media.id) },
        onPlayInsteadOfCurrent = { changes.send(QueueEdit.PlayInstead(id)) }.takeIf { besidePlaying },
        onPlayingAfterThis = { changes.putPlayingAfter(media) }.takeIf { besidePlaying },
        onAddToQueue = null,
        onDownloadVideo = { actions.onDownloadVideo(media) },
        onMoveToTop = { changes.send(QueueEdit.MoveToEdge(listOf(id), top = true)) }.takeIf { index > 0 },
        onMoveToBottom = { changes.send(QueueEdit.MoveToEdge(listOf(id), top = false)) }
            .takeIf { index < queue.entries.lastIndex },
        inGroup = inGroup,
        trailing = if (numbering) {
            {}
        } else {
            drag?.let { row -> { RowGrip(row, id) } }
        },
    )
}

@Composable
private fun playNextOf(surface: QueueSurface, entry: QueueEntry): (() -> Unit)? {
    val there = surface.onPlayNext
    val here = LocalItemActions.current
    return when {
        there != null -> { { there(entry) } }
        here != null -> { { here.queue(listOf(entry.item.item), next = true) } }
        else -> null
    }
}

@Composable
private fun Modifier.lifted(lifted: Boolean): Modifier {
    val card = queueCardShape()
    return graphicsLayer {
        shadowElevation = if (lifted) DRAG_ELEVATION else 0f
        shape = card
        scaleX = if (lifted) DRAG_SCALE else 1f
        scaleY = scaleX
    }
}

@Composable
private fun RowGrip(drag: QueueRowDrag, id: String) =
    QueueDragHandle(drag, stringResource(R.string.queue_reorder), Modifier.testTag(queueRowGripTag(id)))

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
    paused: Boolean = !isPlaying,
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
            text = stringResource(
                when {
                    folded && paused -> R.string.queue_paused_from_group
                    folded -> R.string.queue_now_playing_from_group
                    paused -> R.string.queue_group_paused_here
                    else -> R.string.queue_now_playing
                },
            ),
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
private const val ENTRY_ROW = "entry"
private const val DRAG_ELEVATION = 12f
private const val DRAG_SCALE = 1.02f
