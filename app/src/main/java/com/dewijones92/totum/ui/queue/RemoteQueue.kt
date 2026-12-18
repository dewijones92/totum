package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.toQueueEntry
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.targets.stillToCome
import com.dewijones92.totum.ui.common.EmptyState
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.rowFacts

@Composable
fun RemoteQueue(targets: TargetsRepository, id: String, modifier: Modifier = Modifier) {
    val states by targets.targets.collectAsStateWithLifecycle()
    val colours by targets.colours.collectAsStateWithLifecycle()
    val state = states.firstOrNull { it.target.id == id }
    val colour = TargetColours.of(colours, id).asColour()
    val showsJump = state?.let(::remoteQueueShowsJump) == true
    val picks = rememberOrderPicks(id)
    LaunchedEffect(id, state != null, showsJump) {
        Diag.log(
            "queue",
            "dewidebug the queue header on target $id shows the title " +
                "[jump=$showsJump known=${state != null}]; sort, filter, shuffle, collapse, clear and " +
                "send-to are not offered because the device's list takes only play, pause, jump, remove and " +
                "put in order",
        )
    }
    if (state == null) {
        Column(modifier = modifier.fillMaxWidth()) {
            RemoteQueueHeader(onJump = null)
            EmptyState(
                icon = Icons.AutoMirrored.Filled.QueueMusic,
                headline = stringResource(R.string.target_waiting_headline, targets.targetOf(id)?.label ?: id),
                supportingText = stringResource(R.string.target_waiting_hint),
                modifier = Modifier.weight(1f),
            )
        }
        return
    }
    val listState = rememberLazyListState()
    val jump = rememberJumpToPlayingOnTarget(listState, state)
    val onOrderingDone = rememberRemoteOrderingDone(targets, picks, state, LocalSnackbarOffers.current)
    val playingAfterThis = rememberPlayingAfterThisOnTarget(targets, LocalSnackbarOffers.current)
    val afterThis = playingAfterThis.takeIf { showsJump }?.let { place -> { media: MediaItem -> place(state, media) } }
    LaunchedEffect(state.entries, picks.active) {
        if (picks.active) picks.retainOnly(state.entries.mapTo(HashSet()) { it.item.itemId })
    }
    Column(modifier = modifier.fillMaxWidth()) {
        RemoteQueueHeader(
            onJump = jump.takeIf { showsJump },
            onPutInOrder = { picks.begin(emptyList(), "the header button") }
                .takeIf { state.entries.size > 1 && !picks.active },
        )
        if (picks.active) PutInOrderBar(picks, onOrderingDone)
        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth().testTag(REMOTE_LIST_TAG)) {
            item(key = "status") { RemoteStatus(targets, state, colour) }
            if (state.entries.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.AutoMirrored.Filled.QueueMusic,
                        headline = stringResource(R.string.target_empty_headline, state.target.label),
                        supportingText = stringResource(R.string.target_empty_hint),
                        modifier = Modifier.heightIn(min = EMPTY_MIN_HEIGHT),
                    )
                }
            } else {
                item(key = "queue-heading") { RemoteQueueHeading(state) }
                itemsIndexed(state.entries, key = { index, entry -> remoteRowKey(entry, index) }) { index, entry ->
                    val previous = state.entries.getOrNull(index - 1)
                    val group = entry.groupId
                    if (group != null && group != previous?.groupId) {
                        RemoteGroupHeader(entry.groupTitle ?: group, colour)
                    }
                    val playing = index == state.at
                    RemoteRow(
                        targets,
                        state.target.id,
                        index,
                        entry,
                        playing = playing,
                        deckPlaying = state.playing,
                        progress = state.progressOrNull(),
                        picks = picks,
                        onPlayingAfterThis = afterThis,
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoteGroupHeader(title: String, colour: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp),
    ) {
        Box(Modifier.size(GROUP_DOT).background(colour, CircleShape))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun RemoteQueueHeading(state: TargetState) {
    val stillToCome = state.stillToCome().size
    LaunchedEffect(state.target.id, stillToCome, state.entries.size, state.at) {
        Diag.log(
            "queue",
            "dewidebug the queue heading on target ${state.target.id} counts $stillToCome still to come " +
                "[entries=${state.entries.size} current=${state.at}]; the player's Up next counts the same",
        )
    }
    Text(
        stringResource(R.string.target_queue_heading, state.target.label, stillToCome),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp)
            .testTag(REMOTE_QUEUE_HEADING_TAG),
    )
}

@Composable
private fun RemoteRow(
    targets: TargetsRepository,
    id: String,
    index: Int,
    entry: TargetEntry,
    playing: Boolean,
    deckPlaying: Boolean,
    progress: Float?,
    picks: OrderPicks,
    onPlayingAfterThis: ((MediaItem) -> Unit)?,
) {
    val playable = entry.toQueueEntry()?.item ?: return
    val numbering = picks.active
    val itemId = entry.item.itemId
    val numberChoice = picks.numberChoiceFor(itemId, "row #$index")
    Column {
        if (playing) NowPlayingLabel(rememberUpdatedState(progress), deckPlaying)
        MediaItemRow(
            item = playable.item,
            subtitleLines = rowFacts(playable.item, playable.pillar) +
                listOfNotNull(
                    entry.addedBy?.let { stringResource(R.string.target_added_by, it) },
                    stringResource(R.string.target_loops).takeIf { entry.loop },
                ),
            pillar = playable.pillar,
            modifier = Modifier.testTag("$REMOTE_ROW_TAG-$index"),
            thumbnailOverlay = picks.numberOf(itemId)?.let { n -> { OrderBadge(n) } },
            onLongPress = numberChoice?.onLongPress,
            onLongPressLabel = numberChoice?.label,
            onPutInOrderFromHere = { picks.begin(listOf(itemId), "the menu of row #$index") }
                .takeUnless { numbering },
            onPlayingAfterThis = onPlayingAfterThis?.takeUnless { playing }?.let { place -> { place(playable.item) } },
            onPlay = {
                if (numbering) {
                    picks.toggle(itemId)
                } else if (!playing) {
                    targets.act(id, TargetControl(TargetAction.JUMP, index = index, itemId = entry.item.itemId))
                } else if (!deckPlaying) {
                    targets.act(id, TargetControl(TargetAction.PLAY))
                } else {
                    Diag.log("targets", "$id: the playing row ${entry.item.itemId} was tapped; it keeps playing")
                }
            },
            onPlayNext = { targets.playNextOn(id, entry) },
            onAddToQueue = null,
            onPeek = null,
            onRemoveFromQueue = {
                targets.act(id, TargetControl(TargetAction.REMOVE, index = index, itemId = entry.item.itemId))
            },
        )
    }
}

const val REMOTE_ROW_TAG = "remote-queue-row"
const val REMOTE_LIST_TAG = "remote-queue-list"
const val REMOTE_CARD_TAG = "remote-card"
const val REMOTE_HEADING_TAG = "remote-heading"
const val REMOTE_VOLUME_TAG = "remote-volume"
const val REMOTE_QUEUE_HEADING_TAG = "remote-queue-heading"
private val GROUP_DOT = 10.dp
private val EMPTY_MIN_HEIGHT = 240.dp
