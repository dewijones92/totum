package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.queue.GroupDestination
import com.dewijones92.totum.domain.TimeLeft
import com.dewijones92.totum.music.DISCOVER_GROUP_PREFIX
import com.dewijones92.totum.music.RADIO_GROUP_PREFIX
import com.dewijones92.totum.ui.common.MediaSort

internal data class GroupHeaderModel(
    val groupId: String,
    val isFirstRun: Boolean,
    val title: String,
    val count: Int,
    val hidden: Int = 0,
    val collapsed: Boolean,
    val containsNowPlaying: Boolean,
    val draggable: Boolean,
    val playing: Boolean = false,
    val downloading: Boolean = true,
    val timeLeft: TimeLeft? = null,
    val liveRadio: Boolean = false,
    val topsUp: Boolean = true,
    val addedKnown: Boolean = true,
    /** Only what it is called and what is needed to act on it, for when the whole heading would fill the page. */
    val short: Boolean = false,
) {
    val offersTune: Boolean get() = liveRadio && isFirstRun
    val endless: Boolean get() = topsUp && groupId.startsWith(RADIO_GROUP_PREFIX)
    val discover: Boolean get() = groupId.startsWith(DISCOVER_GROUP_PREFIX)
}

internal data class GroupHeaderActions(
    val onToggle: () -> Unit,
    val onRemove: () -> Unit,
    val onMove: (GroupDestination) -> Unit,
    val onShuffle: () -> Unit,
    val onShuffleAndPlay: () -> Unit,
    val onSetDownload: ((Boolean) -> Unit)? = null,
    val onPullNew: (() -> Unit)? = null,
    val onSort: ((MediaSort) -> Unit)? = null,
    val onSelect: (() -> Unit)? = null,
    val onStartAgain: (() -> Unit)? = null,
    val onPickDownloads: (() -> Unit)? = null,
    val homeAhead: Int? = null,
    val onKeepAtHome: ((Int?) -> Unit)? = null,
    val onShare: (() -> Unit)? = null,
    val onSendToPhone: (() -> Unit)? = null,
    val onTune: (() -> Unit)? = null,
)

@Composable
internal fun GroupHeader(
    model: GroupHeaderModel,
    actions: GroupHeaderActions,
    drag: QueueRowDrag?,
    closesThePanel: Boolean = true,
) {
    val lifted = drag?.isDragging == true
    val place = GroupPlace(
        groupId = model.groupId,
        heading = true,
        first = true,
        last = closesThePanel || lifted,
        holdsPlaying = model.containsNowPlaying,
    )
    var foldedByDrag by remember { mutableStateOf(false) }
    val expandOrCollapse = stringResource(
        if (model.collapsed) R.string.queue_group_expand_action else R.string.queue_group_collapse_action,
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .graphicsLayer {
                shadowElevation = if (lifted) DRAG_ELEVATION else 0f
                shape = panelShape(place)
            }
            .fillMaxWidth()
            .groupPanel(place)
            .clickable(onClickLabel = expandOrCollapse, onClick = actions.onToggle)
            .then(if (model.isFirstRun) Modifier.testTag(queueGroupHeaderTag(model.groupId)) else Modifier)
            .padding(start = 16.dp, end = 16.dp, top = PANEL_GAP + model.air, bottom = model.air),
    ) {
        Icon(
            imageVector = if (model.collapsed) Icons.Filled.ChevronRight else Icons.Filled.ExpandMore,
            contentDescription = stringResource(
                if (model.collapsed) R.string.queue_group_expand else R.string.queue_group_collapse,
                model.title,
            ),
            tint = groupInk(model),
        )
        TuneButtonUnder(
            model.title,
            actions.onTune.takeIf { model.offersTune && !model.short },
            Modifier.weight(1f).padding(start = 4.dp),
        ) { GroupTitle(model, Modifier) }
        if (model.count > 1 && !model.short) GroupShufflePlay(model, actions.onShuffleAndPlay)
        GroupMenuButton(model, actions)
        if (model.draggable && drag != null) {
            QueueDragHandle(
                drag = drag,
                description = stringResource(R.string.queue_group_reorder, model.title),
                modifier = Modifier.testTag(queueGroupHandleTag(model.groupId)),
                group = true,
                onPickedUp = {
                    foldedByDrag = !model.collapsed
                    if (foldedByDrag) actions.onToggle()
                },
                onDropped = {
                    if (foldedByDrag) actions.onToggle()
                    foldedByDrag = false
                },
            )
        }
    }
}

@Composable
internal fun UngroupedHeader(count: Int, containsNowPlaying: Boolean, playing: Boolean, short: Boolean = false) {
    val model = GroupHeaderModel(
        groupId = UNGROUPED_ID,
        isFirstRun = true,
        title = pluralStringResource(R.plurals.queue_added_by_you, count, count),
        count = count,
        collapsed = false,
        containsNowPlaying = containsNowPlaying,
        draggable = false,
        playing = playing,
        short = short,
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(QUEUE_UNGROUPED_HEADER_TAG)
            .padding(start = 44.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    ) {
        GroupTitle(model, Modifier.weight(1f))
    }
}

@Composable
private fun GroupShufflePlay(model: GroupHeaderModel, onClick: () -> Unit) {
    val tag = if (model.isFirstRun) Modifier.testTag(queueGroupShufflePlayTag(model.groupId)) else Modifier
    IconButton(onClick = onClick, modifier = tag) {
        Icon(
            Icons.Filled.Shuffle,
            contentDescription = stringResource(R.string.queue_group_shuffle_play, model.title),
            tint = groupInk(model),
        )
    }
}

@Composable
private fun GroupTitle(model: GroupHeaderModel, modifier: Modifier) {
    Column(modifier = modifier) {
        Text(
            text = if (model.containsNowPlaying) {
                stringResource(
                    R.string.queue_group_title_playing,
                    model.title
                )
            } else {
                model.title
            },
            style = MaterialTheme.typography.titleSmall,
            color = groupInk(model),
        )
        if (!model.short) GroupFacts(model)
    }
}

@Composable
private fun GroupFacts(model: GroupHeaderModel) {
    if (model.containsNowPlaying) {
        Text(
            text = stringResource(
                if (model.playing) R.string.queue_group_playing_now else R.string.queue_group_paused_here
            ),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.testTag(QUEUE_GROUP_PLAYING_TAG),
        )
    }
    if (model.endless) {
        Text(
            text = stringResource(
                when {
                    model.discover && model.liveRadio -> R.string.queue_group_discover
                    model.discover -> R.string.queue_group_discover_idle
                    model.liveRadio -> R.string.queue_group_endless
                    else -> R.string.queue_group_radio_idle
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = groupInk(model, muted = true),
            modifier = Modifier.testTag(QUEUE_GROUP_ENDLESS_TAG),
        )
    }
    model.timeLeft?.takeUnless { model.endless }?.let { left ->
        Text(
            text = timeLeftWords(left),
            style = MaterialTheme.typography.bodySmall,
            color = groupInk(model, muted = true),
            modifier = Modifier.testTag(QUEUE_GROUP_TIME_LEFT_TAG),
        )
    }
    if (model.hidden > 0) {
        Text(
            text = pluralStringResource(R.plurals.queue_group_hidden, model.hidden, model.hidden),
            style = MaterialTheme.typography.bodySmall,
            color = groupInk(model, muted = true),
        )
    }
}

internal fun queueGroupHeaderTag(groupId: String): String = "queue-group-header-$groupId"

internal fun queueGroupMenuTag(groupId: String): String = "queue-group-menu-$groupId"

internal fun queueGroupShufflePlayTag(groupId: String): String = "queue-group-shuffle-play-$groupId"

internal fun queueRowGripTag(itemId: String): String = "queue-grip-$itemId"

internal fun queueGroupHandleTag(groupId: String): String = "queue-group-handle-$groupId"

private val GroupHeaderModel.air: Dp get() = if (short) 0.dp else 6.dp

private const val DRAG_ELEVATION = 12f

internal const val QUEUE_GROUP_ENDLESS_TAG = "queue-group-endless"

internal const val QUEUE_GROUP_TIME_LEFT_TAG = "queue-group-time-left"

internal const val QUEUE_GROUP_PLAYING_TAG = "queue-group-playing"
internal const val QUEUE_UNGROUPED_HEADER_TAG = "queue-ungrouped-header"
private const val UNGROUPED_ID = "added-by-you"
