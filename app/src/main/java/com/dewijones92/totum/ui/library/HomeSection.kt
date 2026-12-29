package com.dewijones92.totum.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.backup.titleOf
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.home.HomeHeard
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.OutboxEntry
import com.dewijones92.totum.data.home.QueuedJob
import com.dewijones92.totum.data.home.QueuedPhoneSend
import com.dewijones92.totum.data.home.QueuedShare
import com.dewijones92.totum.data.home.busy
import com.dewijones92.totum.data.home.retrying
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.StorageUsage
import com.dewijones92.totum.domain.pillar
import com.dewijones92.totum.jobs.agoText
import com.dewijones92.totum.ui.common.DownloadDetailsButton
import com.dewijones92.totum.ui.common.DownloadFactsLine
import com.dewijones92.totum.ui.common.HomeRow
import com.dewijones92.totum.ui.common.LocalItemShield
import com.dewijones92.totum.ui.common.LocalNow
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.downloadStateOf
import com.dewijones92.totum.ui.common.homeStateText
import com.dewijones92.totum.ui.common.rowFacts
import com.dewijones92.totum.ui.common.told

class HomeSection(
    val available: Boolean = false,
    val jobs: List<HomeJob> = emptyList(),
    val onCancel: (MediaItemId) -> Unit = {},
    val onRetry: (MediaItemId) -> Unit = {},
    val onCopy: (MediaItemId) -> Unit = {},
    val onMove: (MediaItemId) -> Unit = {},
    val onPlay: (PlayableItem) -> Unit = {},
    val storage: StorageUsage? = null,
    val onStop: (MediaItemId) -> Unit = {},
    val heard: HomeHeard = HomeHeard.Never,
    val waiting: List<OutboxEntry> = emptyList(),
    val onWithdraw: (String) -> Unit = {},
    val onRetryMany: (Collection<MediaItemId>) -> Unit = {},
) {
    val stale: Boolean get() = heard is HomeHeard.LastHeard

    val listed: List<HomeJob> get() = if (stale) jobs else jobs.filterNot { it.inFlight }

    val live: List<HomeJob> get() = if (stale) emptyList() else jobs

    fun removeOrStop(job: HomeJob) {
        val id = MediaItemId(job.id)
        if (job.busy) onStop(id) else onCancel(id)
    }
}

@androidx.compose.runtime.Composable
internal fun HomeHeardLine(heard: HomeHeard, modifier: Modifier = Modifier) {
    val at = (heard as? HomeHeard.LastHeard)?.atEpochMs ?: return
    val context = LocalContext.current
    val now = LocalNow.current.toEpochMilli()
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).testTag(HOME_HEARD_TAG)) {
        Text(
            stringResource(R.string.home_last_heard, context.agoText(at, now)),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(stringResource(R.string.home_last_heard_note), style = MaterialTheme.typography.bodySmall)
    }
}

@androidx.compose.runtime.Composable
private fun OutboxRow(entry: OutboxEntry, home: HomeSection) {
    val context = LocalContext.current
    val now = LocalNow.current.toEpochMilli()
    val title = when (entry) {
        is QueuedJob -> LocalItemShield.current.titleOf(entry.request.item)
        is QueuedShare -> entry.title
        is QueuedPhoneSend -> entry.title
    }
    val modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    Column(modifier.testTag("$HOME_WAITING_TAG-${entry.key}")) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            if (entry is QueuedPhoneSend) {
                stringResource(
                    R.string.home_outbox_phone_state,
                    entry.toLabel,
                    context.agoText(entry.queuedAtEpochMs, now)
                )
            } else {
                stringResource(R.string.home_outbox_state, context.agoText(entry.queuedAtEpochMs, now))
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        TextButton(onClick = { home.onWithdraw(entry.key) }) { Text(stringResource(R.string.home_outbox_withdraw)) }
    }
}

internal fun LazyListScope.homeBody(home: HomeSection, groups: GroupContext = GroupContext()) {
    if (home.stale) item(key = "home-heard") { HomeHeardLine(home.heard) }
    home.waiting.forEach { entry -> item(key = "home-waiting-${entry.key}") { OutboxRow(entry, home) } }
    home.storage?.let { storage ->
        item(key = "home-storage") { StorageSummary(storage, R.string.home_storage, R.string.home_storage_with_free) }
    }
    foldedRows(
        list = home.jobs,
        section = "home",
        context = groups,
        keyOf = { it.id },
        titleOf = { it.item.author },
        kindOf = { it.mediaItem().contentKind },
        onRetryMany = home.onRetryMany.takeUnless { home.stale },
        mayRetry = { it.state == HomeJobState.FAILED },
        row = { job -> HomeJobRow(job, home) },
    )
}

@androidx.compose.runtime.Composable
private fun HomeJobRow(job: HomeJob, home: HomeSection) {
    val id = MediaItemId(job.id)
    val playable = job.item.toPlayable()
    val local = downloadStateOf(id)
    val onPhone = local is DownloadState.Downloaded
    val staleBusy = home.stale && (job.busy || job.retrying)
    Column(Modifier.fillMaxWidth().testTag("$HOME_JOB_TAG-${job.id}")) {
        if (playable != null) {
            MediaItemRow(
                item = playable.item,
                subtitleLines = rowFacts(playable.item, playable.pillar),
                pillar = playable.pillar,
                onPlay = { home.onPlay(playable) },
            )
        } else {
            Text(LocalItemShield.current.titleOf(job.item), Modifier.padding(horizontal = 16.dp))
            Text(homeStateText(job, onPhone, stale = home.stale), Modifier.padding(horizontal = 16.dp))
        }
        if (staleBusy && playable != null) {
            Text(
                homeStateText(job, onPhone, stale = true),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp).testTag("$HOME_STALE_TAG-${job.id}"),
            )
        } else if (!staleBusy) {
            HomeProgress(job)
        }
        if (!home.stale) DownloadFactsLine(id, job.told(job.mediaItem().pillar), Modifier.padding(horizontal = 16.dp))
        if (!home.stale) HomeButtons(job, local, home)
    }
}

@androidx.compose.runtime.Composable
private fun HomeProgress(job: HomeJob) {
    if (job.state != HomeJobState.DOWNLOADING) return
    val total = job.totalBytes
    val modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)
    if (total != null && total > 0) {
        LinearProgressIndicator(progress = { (job.bytes.toFloat() / total).coerceIn(0f, 1f) }, modifier = modifier)
    } else {
        LinearProgressIndicator(modifier)
    }
}

@androidx.compose.runtime.Composable
private fun HomeButtons(job: HomeJob, local: DownloadState, home: HomeSection) {
    val id = MediaItemId(job.id)
    val offers = HomeRow.offers(job, local)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        if (offers.copyNow) {
            TextButton(onClick = { home.onCopy(id) }, Modifier.testTag("$HOME_COPY_TAG-${job.id}")) {
                Text(stringResource(R.string.home_copy_now))
            }
        }
        if (offers.copyNow) {
            TextButton(onClick = { home.onMove(id) }, Modifier.testTag("$HOME_MOVE_TAG-${job.id}")) {
                Text(stringResource(R.string.home_move_to_phone))
            }
        }
        if (offers.retry) {
            TextButton(onClick = { home.onRetry(id) }) {
                Text(stringResource(offers.retryWords))
            }
        }
        TextButton(onClick = { home.removeOrStop(job) }) { Text(stringResource(offers.remove)) }
        val item = job.mediaItem()
        val fetchAnyway = { home.onRetry(id) }.takeIf { offers.retryWords == R.string.downloads_fetch_anyway }
        DownloadDetailsButton(item, job.told(item.pillar), fetchAnyway)
    }
}

const val HOME_JOB_TAG = "home-job"
const val HOME_HEARD_TAG = "home-heard"
const val HOME_STALE_TAG = "home-stale"
const val HOME_WAITING_TAG = "home-waiting"
const val HOME_COPY_TAG = "home-copy"
const val HOME_MOVE_TAG = "home-move"
