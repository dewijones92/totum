package com.dewijones92.totum.ui.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadFolds
import com.dewijones92.totum.data.download.Folded
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.ui.common.HeldAtTheTop
import com.dewijones92.totum.ui.common.ListPlace
import com.dewijones92.totum.ui.common.rowCard

@Suppress("LongParameterList")
internal fun <T> LazyListScope.foldedRows(
    list: List<T>,
    section: String,
    context: GroupContext,
    keyOf: (T) -> String,
    titleOf: (T) -> String?,
    kindOf: (T) -> MediaContentKind?,
    row: @Composable (T) -> Unit,
    tint: @Composable () -> Color = { MaterialTheme.colorScheme.surfaceContainerLow },
    onCancelMany: ((Collection<MediaItemId>) -> Unit)? = null,
    onRetryMany: ((Collection<MediaItemId>) -> Unit)? = null,
    mayRetry: (T) -> Boolean = { true },
) {
    foldedRows(
        rows = DownloadFolds.fold(list, keyOf, titleOf, kindOf),
        section = section,
        context = context,
        keyOf = keyOf,
        row = row,
        group = { group, spot ->
            val cancelMany = onCancelMany
            val failed = if (onRetryMany == null) emptyList() else group.entries.filter(mayRetry)
            DownloadGroupCard(
                spot = spot,
                title = stringResource(R.string.download_group_title, group.emoji, group.title),
                countLine = groupFilesLine(group.emoji, group.entries.size),
                tint = tint(),
                onCancel = cancelMany?.let { cancel ->
                    {
                        cancel(group.entries.map { MediaItemId(keyOf(it)) })
                    }
                },
                cancelLabel = pluralStringResource(
                    R.plurals.download_group_cancel,
                    group.entries.size,
                    group.entries.size,
                ),
                onRetry = onRetryMany?.takeIf { failed.isNotEmpty() }?.let { retry ->
                    {
                        Diag.log(
                            "downloads",
                            "dewidebug group ${spot.key}: try again asked for ${failed.size} failed file(s) " +
                                "of ${group.entries.size}",
                        )
                        retry(failed.map { MediaItemId(keyOf(it)) })
                    }
                },
                retryLabel = pluralStringResource(R.plurals.download_group_retry, failed.size, failed.size),
            )
        },
    )
}

@Suppress("LongParameterList")
internal fun <T> LazyListScope.foldedRows(
    rows: List<Folded<T>>,
    section: String,
    context: GroupContext,
    keyOf: (T) -> String,
    group: @Composable (Folded.Many<T>, GroupSpot) -> Unit,
    row: @Composable (T) -> Unit,
) {
    rows.forEach { folded ->
        when (folded) {
            is Folded.One -> item(key = "$section-${keyOf(folded.entry)}") { row(folded.entry) }
            is Folded.Many -> {
                val groupKey = "$section-group-${folded.hash}"
                stickyHeader(key = groupKey) { index ->
                    GroupInItsPlace(context, groupKey, index) { spot -> group(folded, spot) }
                }
                if (context.open.isOpen(groupKey)) {
                    items(folded.entries.size, key = { "$groupKey-${keyOf(folded.entries[it])}" }) {
                        row(folded.entries[it])
                    }
                }
                // The last heading above the rows is the one that stays. What follows is in no group: none from here.
                stickyHeader(key = "$groupKey-end") { Spacer(Modifier.height(1.dp)) }
            }
        }
    }
}

/** Where the card of a group is drawn: whole in its own place, [short] while it is held over the group's files. */
internal class GroupSpot(val key: String, val isOpen: Boolean, val short: Boolean, val onToggle: () -> Unit)

/** The card of an open group stays at the top of the list while its files go by, as a queue heading does (ADR 326). */
@Composable
private fun GroupInItsPlace(context: GroupContext, key: String, index: Int, card: @Composable (GroupSpot) -> Unit) {
    val place = context.place
    val isOpen = context.open.isOpen(key)
    if (place == null) {
        card(GroupSpot(key, isOpen, short = false) { context.open.toggle(key) })
        return
    }
    val held by remember(place, index) { derivedStateOf { place.list.firstVisibleItemIndex > index } }
    HeldAtTheTop(place, key, held, alwaysShort = true) { short ->
        card(
            GroupSpot(key, isOpen, short) {
                if (held) place.showNext("closing $key") { ListPlace.Top(index) }
                context.open.toggle(key)
            },
        )
    }
}

/** When short it keeps its name, its count and the fold: closing the group brings the whole card and its buttons. */
@Composable
internal fun DownloadGroupCard(
    spot: GroupSpot,
    title: String,
    countLine: String,
    tint: Color,
    modifier: Modifier = Modifier,
    detail: String? = null,
    progress: GroupProgress? = null,
    onCancel: (() -> Unit)? = null,
    cancelLabel: String = "",
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "",
) {
    val isOpen = spot.isOpen
    Column(
        modifier = modifier
            .fillMaxWidth()
            .rowCard(tint, MaterialTheme.shapes.large)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag(DOWNLOAD_GROUP_TAG),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    countLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(DOWNLOAD_GROUP_COUNT_TAG),
                )
                detail?.takeUnless { spot.short }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            IconButton(
                onClick = {
                    val what = if (isOpen) "closed" else "opened"
                    Diag.log("downloads", "dewidebug group ${spot.key} $what by the user [held=${spot.short}]")
                    spot.onToggle()
                },
                modifier = Modifier.testTag(DOWNLOAD_GROUP_TOGGLE_TAG),
            ) {
                Icon(
                    imageVector = if (isOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = stringResource(
                        if (isOpen) R.string.download_group_hide else R.string.download_group_show,
                    ),
                )
            }
        }
        if (!spot.short) {
            progress?.let { GroupProgressBar(it.fraction) }
            onRetry?.let {
                TextButton(onClick = it, modifier = Modifier.testTag(DOWNLOAD_GROUP_RETRY_TAG)) { Text(retryLabel) }
            }
            onCancel?.let {
                TextButton(onClick = it, modifier = Modifier.testTag(DOWNLOAD_GROUP_CANCEL_TAG)) { Text(cancelLabel) }
            }
        }
    }
}

@Composable
private fun GroupProgressBar(fraction: Float?) {
    val bar = Modifier.fillMaxWidth().padding(top = 6.dp, end = 12.dp)
    if (fraction != null) {
        LinearProgressIndicator(progress = { fraction }, modifier = bar)
    } else {
        LinearProgressIndicator(bar)
    }
}

@Composable
internal fun ActiveGroupCard(
    group: Folded.Many<ActiveDownload>,
    spot: GroupSpot,
    groups: GroupContext,
    onCancelMany: (Collection<MediaItemId>) -> Unit,
) {
    val summary = summarise(group.entries, groups.finishedByHash[group.hash] ?: 0)
    DownloadGroupCard(
        spot = spot,
        title = stringResource(R.string.download_group_title, group.emoji, group.title),
        countLine = if (summary.finished > 0) {
            pluralStringResource(
                R.plurals.download_group_files_of,
                summary.total,
                group.emoji,
                summary.finished,
                summary.total,
            )
        } else {
            groupFilesLine(group.emoji, summary.files)
        },
        tint = MaterialTheme.colorScheme.surfaceContainerLow,
        detail = pluralStringResource(
            R.plurals.download_group_detail,
            summary.running,
            summary.running,
            summary.waiting,
        ),
        progress = GroupProgress(summary.fraction),
        onCancel = {
            Diag.log(
                "downloads",
                "dewidebug group ${group.hash}: cancel asked for ${group.entries.size} file(s) " +
                    "(${summary.running} running, ${summary.waiting} waiting; ${summary.finished} finished are kept)",
            )
            onCancelMany(group.entries.map { it.id })
        },
        cancelLabel = pluralStringResource(R.plurals.download_group_cancel, summary.files, summary.files),
    )
}

internal class GroupProgress(val fraction: Float?)

@Composable
internal fun rememberDownloadGroups(
    downloaded: List<LibraryViewModel.Entry>,
    homeJobs: List<HomeJob>,
    running: RunningDownloads,
    listState: LazyListState,
): GroupContext {
    val finishedByHash = remember(downloaded, homeJobs, running.active, running.retrying) {
        val finished = downloaded.map { it.item.id.value } +
            homeJobs.filter { it.state == HomeJobState.DONE }.map { it.id }
        finishedOutside(finished, running.active.map { it.id.value } + running.retrying.map { it.id.value })
    }
    val place = remember(listState) { ListPlace(listState) }
    val groups = GroupContext(rememberOpenGroups(), finishedByHash, place)
    val openNow = groups.open.keys()
    SideEffect { place.drawn(openNow) }
    return groups
}

@Composable
internal fun groupFilesLine(emoji: String, count: Int): String =
    pluralStringResource(R.plurals.download_group_files, count, emoji, count)

internal const val DOWNLOAD_GROUP_TAG = "download-group"
internal const val DOWNLOAD_GROUP_COUNT_TAG = "download-group-count"
internal const val DOWNLOAD_GROUP_TOGGLE_TAG = "download-group-toggle"
internal const val DOWNLOAD_GROUP_CANCEL_TAG = "download-group-cancel"
internal const val DOWNLOAD_GROUP_RETRY_TAG = "download-group-retry"
