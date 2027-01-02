package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetNextStack
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.toSnapshot
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.canonicalItemId
import com.dewijones92.totum.targets.TargetDeck
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.ui.common.EmptyState
import com.dewijones92.totum.ui.common.formatClock
import com.dewijones92.totum.ui.family.StaysChosenWhileShown
import com.dewijones92.totum.ui.player.PlayerDestinationTheme
import com.dewijones92.totum.ui.player.asDestination
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun DeviceQueuePage(container: AppContainer, id: String, modifier: Modifier = Modifier) =
    WithDeviceQueue(container, id) { QueuePage(container, it, modifier) }

/** The queue of one device, in that device's colours. */
@Composable
internal fun WithDeviceQueue(container: AppContainer, id: String, content: @Composable (QueueSurface) -> Unit) {
    val targets = container.targets
    val states = targets.targets.collectAsStateWithLifecycle()
    val state = remember(id) { derivedStateOf { states.value.firstOrNull { it.target.id == id } } }
    val target by remember(id) { derivedStateOf { state.value?.target } }
    val colours by targets.colours.collectAsStateWithLifecycle()
    val colour = TargetColours.of(colours, id).asColour()
    PlayerDestinationTheme(target?.asDestination(colour)) {
        content(rememberDeviceSurface(targets, id, state, colour))
    }
}

@Composable
internal fun rememberDeviceSurface(
    targets: TargetsRepository,
    id: String,
    state: State<TargetState?>,
    colour: Color,
): QueueSurface {
    StaysChosenWhileShown(targets, id)
    val deck by remember(state) { derivedStateOf { state.value?.let(::DeckRows) } }
    val snapshot = remember(deck) { deck?.snapshot() ?: QueueSnapshot() }
    val entries = deck?.entries.orEmpty()
    val byId = remember(entries) { entries.associateBy { canonicalItemId(it.item.itemId) } }
    val startsAt by remember(state) { derivedStateOf { state.value?.startsAt.orEmpty() } }
    val carriedOn by remember(state) { derivedStateOf { state.value?.carriedOnNow() } }
    val carriedOnNote = carriedOnWords(carriedOn, nameOfThisPhone(targets))
    return QueueSurface(
        queue = remember(targets, id) { targets.queues.on(id) },
        snapshot = snapshot,
        isPlaying = remember(state) { derivedStateOf { state.value?.playing == true } },
        progress = remember(state) { derivedStateOf { state.value?.progressOrNull() } },
        onPlay = { _, item -> state.value?.let { targets.playRow(it, item) } },
        empty = { EmptyDeviceQueue(targets, id, state, colour) },
        jumpsOnOpen = snapshot.current != null || snapshot.place in snapshot.entries.indices,
        startingId = snapshot.current?.item?.item?.id?.takeIf { deck?.starting == true },
        top = {
            Column {
                state.value?.let { RemoteStatus(targets, it, colour) }
                deck?.let { DeviceQueueHeading(it, stillToCome = snapshot.upNext.size) }
            }
        },
        rowNotes = { item ->
            byId[item.value]?.let { entry ->
                val itemId = entry.item.itemId
                rowNotes(entry, startsAt[itemId], carriedOnNote.takeIf { carriedOn?.itemId == itemId })
            }.orEmpty()
        },
        onPlayNext = { entry -> byId[entry.item.item.id.value]?.let { targets.playNextOn(id, it) } },
        known = deck != null,
        onlyThere = remember(byId) { byId.filterValues { it.onlyThere }.keys.mapTo(HashSet(), ::MediaItemId) },
    )
}

private data class DeckRows(
    val target: Target,
    val entries: List<TargetEntry>,
    val at: Int,
    val anchor: String?,
    val nextStack: TargetNextStack?,
    val starting: Boolean,
) {
    constructor(state: TargetState) : this(
        state.target,
        state.entries,
        state.at,
        state.anchor,
        state.nextStack,
        state.starting,
    )

    fun snapshot(): QueueSnapshot = entries.toSnapshot(at, nextStack, anchor)
}

internal fun TargetDeck.playRow(state: TargetState, item: MediaItemId) {
    val id = state.target.id
    val at = state.entries.indexOfFirst { canonicalItemId(it.item.itemId) == item.value }
    when {
        at < 0 -> Diag.log("targets", "$id: the row ${item.value} was tapped but has left the queue; nothing sent")
        at != state.at ->
            act(id, TargetControl(TargetAction.JUMP, index = at, itemId = state.entries[at].item.itemId))
        !state.playing -> act(id, TargetControl(TargetAction.PLAY))
        else -> Diag.log("targets", "$id: the playing row ${item.value} was tapped; it keeps playing")
    }
}

internal fun TargetState.progressOrNull(): Float? =
    durationMs?.takeIf { it > 0 }?.let { (positionMs.toFloat() / it).coerceIn(0f, 1f) }

@Composable
private fun rowNotes(entry: TargetEntry, startsAtMs: Long?, carriedOn: String?): List<String> = listOfNotNull(
    carriedOn,
    startsAtMs?.let { stringResource(R.string.target_starts_at, formatClock(it.milliseconds)) },
    entry.addedBy?.let { stringResource(R.string.target_added_by, it) },
    stringResource(R.string.target_loops).takeIf { entry.loop },
)

@Composable
private fun DeviceQueueHeading(deck: DeckRows, stillToCome: Int) {
    LaunchedEffect(deck.target.id, stillToCome, deck.entries.size, deck.at) {
        Diag.log(
            "queue",
            "dewidebug the queue heading on target ${deck.target.id} counts $stillToCome still to come " +
                "[entries=${deck.entries.size} current=${deck.at}]; the player's Up next counts the same",
        )
    }
    Text(
        stringResource(R.string.target_queue_heading, deck.target.label, stillToCome),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp)
            .testTag(REMOTE_QUEUE_HEADING_TAG),
    )
}

@Composable
private fun EmptyDeviceQueue(targets: TargetsRepository, id: String, state: State<TargetState?>, colour: Color) {
    val icon = Icons.AutoMirrored.Filled.QueueMusic
    val known = state.value
    if (known == null) {
        EmptyState(
            icon = icon,
            headline = stringResource(R.string.target_waiting_headline, targets.targetOf(id)?.label ?: id),
            supportingText = stringResource(R.string.target_waiting_hint),
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize().testTag(QUEUE_LIST_TAG)) {
        item(key = "status") { RemoteStatus(targets, known, colour) }
        item(key = "empty") {
            EmptyState(
                icon = icon,
                headline = stringResource(R.string.target_empty_headline, known.target.label),
                supportingText = stringResource(R.string.target_empty_hint),
                modifier = Modifier.heightIn(min = EMPTY_MIN_HEIGHT),
            )
        }
    }
}

const val REMOTE_CARD_TAG = "remote-card"
const val REMOTE_HEADING_TAG = "remote-heading"
const val REMOTE_VOLUME_TAG = "remote-volume"
const val REMOTE_QUEUE_HEADING_TAG = "remote-queue-heading"
private val EMPTY_MIN_HEIGHT = 240.dp
