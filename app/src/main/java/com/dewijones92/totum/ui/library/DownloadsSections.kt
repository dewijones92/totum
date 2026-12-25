package com.dewijones92.totum.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.download.Folded
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.withArtworkFrom
import com.dewijones92.totum.downloads.DownloadsSection
import com.dewijones92.totum.downloads.home.chosenForHome
import com.dewijones92.totum.ui.common.KeptLines
import com.dewijones92.totum.ui.common.LengthChipStyle
import com.dewijones92.totum.ui.common.LocalSourceArtwork
import com.dewijones92.totum.ui.common.MediaThumbnail
import com.dewijones92.totum.ui.common.ShownOn
import com.dewijones92.totum.ui.common.clockTime
import com.dewijones92.totum.ui.common.downloadStateOf
import com.dewijones92.totum.ui.common.lengthChipLabel
import com.dewijones92.totum.ui.common.rowCard
import com.dewijones92.totum.ui.common.rowFace

class Sections(
    val current: DownloadsSection? = null,
    val onSection: (DownloadsSection) -> Unit = {},
    val onRetryAll: () -> Unit = {},
    val onClearFailed: () -> Unit = {},
    val onHandOff: ((LibraryViewModel.Failed) -> Unit)? = null,
    val onRetryMany: ((Collection<MediaItemId>) -> Unit)? = null,
)

internal fun handOffTo(container: AppContainer): ((LibraryViewModel.Failed) -> Unit)? =
    if (!container.homeDownloads.available) {
        null
    } else {
        { entry ->
            entry.playable?.let {
                container.homeDownloads.handOff(
                    it,
                    chosenForHome(container.appPreferences.settings.value.downloadChoice),
                    entry.reason,
                )
            }
        }
    }

internal fun LazyListScope.waitingSection(
    waiting: List<Folded<ActiveDownload>>,
    groups: GroupContext,
    onCancel: (MediaItemId) -> Unit,
    onCancelMany: (Collection<MediaItemId>) -> Unit,
) {
    if (waiting.isEmpty()) return
    item { SectionTitle(stringResource(R.string.downloads_waiting_section, waiting.fileCount())) }
    foldedRows(
        rows = waiting,
        section = "waiting",
        context = groups,
        keyOf = { it.id.value },
        group = { group, key -> ActiveGroupCard(group, key, groups, onCancelMany) },
        row = { entry ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .rowCard(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.large)
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            ) {
                Column(Modifier.weight(1f)) { DownloadCardHeader(entry.item) }
                TextButton(onClick = { onCancel(entry.id) }) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

internal fun LazyListScope.inProgressBody(
    inProgress: List<ActiveDownload>,
    retrying: List<RetryRow>,
    groups: GroupContext,
    handlers: Handlers,
) {
    val (running, waiting) = foldActive(inProgress).partition { it.stillWorking() }
    runningSection(running, groups, handlers.onCancel, handlers.onCancelMany, handlers.onCancelAll, handlers.onRetry)
    waitingSection(waiting, groups, handlers.onCancel, handlers.onCancelMany)
    retryingSection(retrying, groups, handlers.onRetry, handlers.onCancel, handlers.onCancelMany)
}

@Suppress("LongParameterList")
internal fun LazyListScope.failedBody(
    stopped: List<LibraryViewModel.Failed>,
    total: Int,
    sections: Sections,
    groups: GroupContext,
    onRetry: (MediaItemId) -> Unit,
    onDismiss: (MediaItemId) -> Unit,
) {
    failedActions(total, sections.onRetryAll, sections.onClearFailed)
    failedSection(stopped, onRetry, onDismiss, groups, sections.onHandOff, sections.onRetryMany)
}

class Handlers(
    val onCancel: (MediaItemId) -> Unit,
    val onCancelAll: () -> Unit,
    val onRetry: (MediaItemId) -> Unit,
    val onDismiss: (MediaItemId) -> Unit,
    val onCancelMany: (Collection<MediaItemId>) -> Unit = { ids -> ids.forEach(onCancel) },
)

@Suppress("LongParameterList")
internal class ActiveLists(
    val active: List<ActiveDownload>,
    val retrying: List<RetryRow>,
    val stopped: List<LibraryViewModel.Failed>,
    val groups: GroupContext,
    val home: HomeSection,
    val progress: SectionView,
    val failed: SectionView,
    val atHome: SectionView,
)

internal fun LazyListScope.activeBody(
    current: DownloadsSection,
    lists: ActiveLists,
    sections: Sections,
    handlers: Handlers,
) {
    when (current) {
        DownloadsSection.IN_PROGRESS -> {
            if (lists.home.stale) item(key = "home-heard-in-progress") { HomeHeardLine(lists.home.heard) }
            sectionTools(lists.progress)
            inProgressBody(lists.active, lists.retrying, lists.groups, handlers)
            if (lists.progress.total == 0) sectionEmpty { stringResource(R.string.downloads_none_running) }
        }
        DownloadsSection.FAILED -> {
            sectionTools(lists.failed)
            failedBody(lists.stopped, lists.failed.total, sections, lists.groups, handlers.onRetry, handlers.onDismiss)
            if (lists.failed.total == 0) sectionEmpty { stringResource(R.string.downloads_none_failed) }
        }
        DownloadsSection.ON_THE_PHONE -> Unit
        DownloadsSection.AT_HOME -> {
            sectionTools(lists.atHome)
            homeBody(lists.home, lists.groups)
            if (lists.atHome.total == 0) sectionEmpty { stringResource(R.string.downloads_none_at_home) }
        }
    }
}

internal fun defaultSection(running: Int, failed: Int, onThePhone: Int): DownloadsSection = when {
    running > 0 -> DownloadsSection.IN_PROGRESS
    onThePhone > 0 -> DownloadsSection.ON_THE_PHONE
    failed > 0 -> DownloadsSection.FAILED
    else -> DownloadsSection.ON_THE_PHONE
}

internal fun LibraryViewModel.InProgress.isWaiting(): Boolean = when (state.phase) {
    DownloadPhase.Receiving -> state.downloadedBytes == 0L && state.totalBytes == null
    is DownloadPhase.WaitingForSlot -> true
    DownloadPhase.BehindThePlayer,
    is DownloadPhase.LookingUp,
    is DownloadPhase.WaitingForSignal,
    is DownloadPhase.WaitingForWifi,
    is DownloadPhase.RetryingIn,
    -> false
}

@Composable
internal fun SectionChips(
    current: DownloadsSection,
    running: Int,
    failed: Int,
    onThePhone: Int,
    atHome: Int?,
    onSection: (DownloadsSection) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag(DOWNLOADS_SECTIONS_TAG),
    ) {
        listOf(
            DownloadsSection.IN_PROGRESS to stringResource(R.string.downloads_section_in_progress, running),
            DownloadsSection.FAILED to stringResource(R.string.downloads_section_failed, failed),
            DownloadsSection.ON_THE_PHONE to stringResource(R.string.downloads_section_on_the_phone, onThePhone),
            atHome?.let { DownloadsSection.AT_HOME to stringResource(R.string.downloads_section_at_home, it) },
        ).filterNotNull().forEach { (section, label) ->
            FilterChip(
                selected = section == current,
                onClick = { onSection(section) },
                label = { Text(label) },
                modifier = Modifier.testTag("$DOWNLOADS_SECTIONS_TAG-${section.name.lowercase()}"),
            )
        }
    }
}

internal fun LazyListScope.retryingSection(
    retrying: List<RetryRow>,
    groups: GroupContext,
    onRetryNow: (MediaItemId) -> Unit,
    onCancel: (MediaItemId) -> Unit,
    onCancelMany: (Collection<MediaItemId>) -> Unit,
) {
    if (retrying.isEmpty()) return
    item { SectionTitle(stringResource(R.string.downloads_retrying_section, retrying.size)) }
    foldedRows(
        list = retrying,
        section = "retrying",
        context = groups,
        keyOf = { it.id.value },
        titleOf = { it.item.author },
        kindOf = { it.item.contentKind },
        onCancelMany = onCancelMany,
        row = { entry ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .rowCard(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.large)
                    .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
            ) {
                DownloadCardHeader(entry.item)
                Text(
                    text = stringResource(
                        R.string.downloads_retrying_row,
                        entry.attempt,
                        entry.of,
                        clockTime(entry.atMs),
                        entry.reason
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Row {
                    TextButton(onClick = { onRetryNow(entry.id) }) {
                        Text(stringResource(R.string.downloads_retry_now))
                    }
                    TextButton(onClick = { onCancel(entry.id) }) { Text(stringResource(R.string.cancel)) }
                }
            }
        },
    )
}

internal fun LazyListScope.failedActions(count: Int, onRetryAll: () -> Unit, onClearFailed: () -> Unit) {
    if (count == 0) return
    item {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        ) {
            TextButton(onClick = onRetryAll, modifier = Modifier.testTag(DOWNLOADS_RETRY_ALL_TAG)) {
                Text(stringResource(R.string.downloads_retry_all, count))
            }
            TextButton(onClick = onClearFailed, modifier = Modifier.testTag(DOWNLOADS_CLEAR_FAILED_TAG)) {
                Text(stringResource(R.string.downloads_clear_failed))
            }
        }
    }
}

internal fun LazyListScope.sectionEmpty(text: @Composable () -> String) {
    item {
        Text(
            text = text(),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

internal const val DOWNLOADS_SECTIONS_TAG = "downloads-sections"
internal const val DOWNLOADS_RETRY_ALL_TAG = "downloads-retry-all"
internal const val DOWNLOADS_CLEAR_FAILED_TAG = "downloads-clear-failed"

@Composable
internal fun DownloadCardHeader(
    item: MediaItem,
    status: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val face = item.rowFace()
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MediaThumbnail(
                url = item.withArtworkFrom(LocalSourceArtwork.current).thumbnailUrl,
                contentDescription = null,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.size(DOWNLOAD_THUMB_WIDTH, DOWNLOAD_THUMB_HEIGHT),
                durationLabel = item.lengthChipLabel(face),
                blurred = face.blurThumbnail,
                lengthChip = LengthChipStyle.Compact,
            )
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(face.title, style = MaterialTheme.typography.bodyMedium)
                item.author?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                KeptLines(item, downloadStateOf(item.id), ShownOn.DOWNLOADS)
            }
            trailing()
        }
        status?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            )
        }
    }
}

private val DOWNLOAD_THUMB_WIDTH = 64.dp
private val DOWNLOAD_THUMB_HEIGHT = 36.dp
