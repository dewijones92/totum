package com.dewijones92.totum.ui.player

import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.domain.Listening
import com.dewijones92.totum.domain.searchableText
import com.dewijones92.totum.domain.withArtworkFrom
import com.dewijones92.totum.queue.SkipWhy
import com.dewijones92.totum.ui.common.FilterField
import com.dewijones92.totum.ui.common.FilterToggle
import com.dewijones92.totum.ui.common.ItemActionSheet
import com.dewijones92.totum.ui.common.ItemCardFacts
import com.dewijones92.totum.ui.common.LengthChipStyle
import com.dewijones92.totum.ui.common.LiveBadge
import com.dewijones92.totum.ui.common.LocalSourceArtwork
import com.dewijones92.totum.ui.common.MediaThumbnail
import com.dewijones92.totum.ui.common.NoFilterMatches
import com.dewijones92.totum.ui.common.PlayProgressSliver
import com.dewijones92.totum.ui.common.QueuedRowActions
import com.dewijones92.totum.ui.common.RowGroup
import com.dewijones92.totum.ui.common.ShownOn
import com.dewijones92.totum.ui.common.SwitchListeningButton
import com.dewijones92.totum.ui.common.filter
import com.dewijones92.totum.ui.common.lengthChipLabel
import com.dewijones92.totum.ui.common.playStateOf
import com.dewijones92.totum.ui.common.rememberListFilter
import com.dewijones92.totum.ui.common.rowFace
import com.dewijones92.totum.ui.queue.DrawnRow
import com.dewijones92.totum.ui.queue.GroupPanelHeading
import com.dewijones92.totum.ui.queue.GroupPlace
import com.dewijones92.totum.ui.queue.groupPanel
import com.dewijones92.totum.ui.queue.groupPlaces
import com.dewijones92.totum.ui.queue.namingTheGroup
import com.dewijones92.totum.ui.queue.saysItsGroup

/** The up-next queue: a titled list, tap an entry to jump to it, long-press for its menu, X to remove it. */
@Composable
internal fun UpNextSection(queue: QueueControls) {
    var menuFor by remember { mutableStateOf<Int?>(null) }
    val groupMenu = remember { GroupMenuOfUpNext() }
    val listFilter = rememberListFilter("up next")
    val indexed = remember(queue.upNext) { queue.upNext.mapIndexed { index, entry -> index to entry } }
    val matching = listFilter.filter(indexed, fields = { (_, entry) -> entry.item.item.searchableText })
    val rows = if (listFilter.filtering) matching else matching.take(UP_NEXT_SHOWN)
    val panels = remember(queue.upNext) {
        groupPlaces(queue.upNext.take(UP_NEXT_SHOWN).map { DrawnRow(it.group?.id) }, playingGroup = null)
    }
    val places = panels.takeUnless { listFilter.filtering }.orEmpty()
    menuFor?.let { index -> UpNextRowMenu(queue, index, groupMenu) { menuFor = null } }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = upNextCountText(queue),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            FilterToggle(listFilter, queue.upNext.size)
            SwitchListeningButton("full player")
        }
        FilterField(listFilter, matching.size, queue.upNext.size, inset = 0.dp, hosted = true)
        if (listFilter.filtering && matching.isEmpty()) NoFilterMatches(listFilter.query)
        Column {
            rows.forEachIndexed { at, (index, queued) ->
                key(queued.item.item.id.value) {
                    val place = places.getOrNull(at)
                    if (place?.first == true) {
                        GroupPanelHeading(queued.group?.title.orEmpty(), place.asHeading, side = 0.dp)
                    }
                    Box {
                        UpNextRow(
                            queued = queued,
                            place = place?.underHeading,
                            skip = queue.skips[queued.item.item.id],
                            onPlay = { queue.onPlay(index) },
                            onMenu = { menuFor = index },
                            onRemove = { queue.onRemove(index) },
                        )
                        queued.group?.takeIf { groupMenu.isFor(queued) }?.let { group ->
                            queue.groupMenu?.invoke(group, groupMenu.open) { groupMenu.open = false }
                        }
                    }
                }
            }
        }
        if (!listFilter.filtering && queue.upNext.size > UP_NEXT_SHOWN) {
            Text(
                text = pluralStringResource(
                    R.plurals.player_up_next_more,
                    queue.upNext.size - UP_NEXT_SHOWN,
                    queue.upNext.size - UP_NEXT_SHOWN,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UpNextRowMenu(queue: QueueControls, index: Int, groupMenu: GroupMenuOfUpNext, onDismiss: () -> Unit) {
    val entry = queue.upNext.getOrNull(index) ?: return
    ItemActionSheet(
        entry.item.item,
        onDismiss = onDismiss,
        pillar = entry.item.pillar,
        queued = QueuedRowActions(
            onRemove = { queue.onRemove(index) },
            onMoveToTop = queue.onMoveToEdge?.let { move -> { move(index, true) } },
            onMoveToBottom = queue.onMoveToEdge?.takeIf { index < queue.upNext.lastIndex }
                ?.let { move -> { move(index, false) } },
            onPlayInstead = queue.onPlayInstead?.let { instead -> { instead(index) } },
            onPlayingAfterThis = queue.onPlayingAfterThis?.let { after -> { after(index) } },
        ),
        inGroup = entry.group?.takeIf { queue.groupMenu != null }?.let { group ->
            RowGroup(group.title) { groupMenu.ask(entry) }
        },
    )
}

/** The menu of a row's group. It stays drawn when it closes, because what it asks about is asked from there. */
@Stable
private class GroupMenuOfUpNext {
    private var row by mutableStateOf<String?>(null)
    var open by mutableStateOf(false)

    fun ask(entry: QueueEntry) {
        Diag.log("queue", "dewidebug the menu of group ${entry.group?.id} asked for from Up next in the player")
        row = entry.item.item.id.value
        open = true
    }

    fun isFor(entry: QueueEntry): Boolean = entry.item.item.id.value == row
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UpNextRow(
    queued: QueueEntry,
    place: GroupPlace?,
    skip: SkipWhy?,
    onPlay: () -> Unit,
    onMenu: () -> Unit,
    onRemove: () -> Unit,
) {
    val item = queued.item.item
    val face = item.rowFace()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .groupPanel(place, side = 0.dp)
            .padding(horizontal = if (place == null) 0.dp else 8.dp, vertical = 3.dp)
            .alpha(if (skip == null) 1f else UP_NEXT_SKIPPED_ALPHA)
            .clip(MaterialTheme.shapes.medium)
            .background(
                if (place == null) {
                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = UP_NEXT_ALPHA)
                } else {
                    MaterialTheme.colorScheme.surface
                },
            )
            .saysItsGroup(queued.group?.title.takeIf { place != null })
            .combinedClickable(onClick = onPlay, onLongClick = onMenu)
            .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Column {
            MediaThumbnail(
                url = item.withArtworkFrom(LocalSourceArtwork.current).thumbnailUrl,
                contentDescription = null,
                modifier = Modifier.size(width = UP_NEXT_THUMB_WIDTH, height = UP_NEXT_THUMB_HEIGHT),
                shape = MaterialTheme.shapes.small,
                durationLabel = item.lengthChipLabel(face),
                blurred = face.blurThumbnail,
                lengthChip = LengthChipStyle.Compact,
            )
            PlayProgressSliver(playStateOf(item.id), Modifier.width(UP_NEXT_THUMB_WIDTH))
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        ) {
            LiveBadge(item.id, item.contentKind, Modifier.padding(bottom = 2.dp))
            Text(text = face.title, style = MaterialTheme.typography.titleSmall)
            ItemCardFacts(
                item,
                queued.item.pillar,
                ShownOn.UP_NEXT,
                moreLines = emptyList<String>().namingTheGroup(queued, place),
            )
            skip?.let {
                Text(
                    text = stringResource(it.labelRes()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(UP_NEXT_SKIP_TAG),
                )
            }
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.queue_remove_description))
        }
    }
}

@Composable
private fun upNextCountText(queue: QueueControls): String =
    if (queue.skips.isEmpty()) {
        pluralStringResource(R.plurals.player_up_next_count, queue.upNext.size, queue.upNext.size)
    } else {
        pluralStringResource(
            R.plurals.player_up_next_count_skipped,
            queue.upNext.size,
            queue.upNext.size,
            queue.skips.size,
        )
    }

private const val UP_NEXT_ALPHA = 0.7f
private const val UP_NEXT_SKIPPED_ALPHA = 0.5f
const val UP_NEXT_SKIP_TAG: String = "up-next-skip"

@StringRes
internal fun SkipWhy.labelRes(): Int = when (this) {
    is SkipWhy.PassedOver -> R.string.up_next_skip_finished
    is SkipWhy.OtherKind -> if (kind == Listening.MUSIC) R.string.up_next_skip_music else R.string.up_next_skip_talk
    SkipWhy.IsPlaying -> R.string.up_next_skip_playing
}

private val UP_NEXT_THUMB_WIDTH = 80.dp
private val UP_NEXT_THUMB_HEIGHT = 45.dp
private const val UP_NEXT_SHOWN = 8
