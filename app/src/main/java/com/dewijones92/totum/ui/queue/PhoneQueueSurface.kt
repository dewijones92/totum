package com.dewijones92.totum.ui.queue

import android.content.res.Resources
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.playback.isLoading
import com.dewijones92.totum.queue.GroupDownload
import com.dewijones92.totum.queue.PhoneQueueEdits
import com.dewijones92.totum.ui.common.EmptyState
import com.dewijones92.totum.ui.common.rememberField

@Composable
internal fun rememberPhoneSurface(container: AppContainer): QueueSurface {
    val queue = container.playbackQueue
    val snapshot by queue.state.collectAsStateWithLifecycle()
    val starting by queue.starting.collectAsStateWithLifecycle()
    val speed by container.chosenSpeed.collectAsStateWithLifecycle()
    val activeItemId by container.playbackController.rememberField { it?.itemId }
    return QueueSurface(
        queue = remember(queue) { PhoneQueueEdits(queue) },
        snapshot = snapshot,
        isPlaying = container.playbackController.rememberField { it?.isPlaying == true },
        progress = container.playbackController.rememberField { it?.progress },
        onPlay = { index, id -> queue.jumpTo(index, expected = id) },
        empty = { EmptyQueue() },
        startingId = starting?.id,
        timeLeft = remember(queue, speed) { TimeLeftRule(speed) { queue.passOver(it) == null } },
        phone = rememberPhoneTools(container),
        underWay = container.playbackController.rememberField { it != null && (it.isPlaying || it.isLoading()) },
        activeItemId = activeItemId,
    )
}

@Composable
private fun rememberPhoneTools(container: AppContainer): PhoneQueueTools {
    val resources = LocalResources.current
    val offline by remember(container) { container.offlineChanges }.collectAsStateWithLifecycle(container.isOffline())
    val groupChoices by container.groupDownloads.choices.collectAsStateWithLifecycle()
    val homeAhead by container.homeAhead.keep.collectAsStateWithLifecycle()
    val liveRadio by container.musicRadio.liveGroupId.collectAsStateWithLifecycle()
    return PhoneQueueTools(
        offline = offline,
        downloading = { groupChoices[it] == GroupDownload.YES },
        onSetDownload = { id, on ->
            container.groupDownloads.choose(id, if (on) GroupDownload.YES else GroupDownload.NO, "the group's menu")
        },
        onPullNew = { id -> pulled(resources, container, id) },
        homeAheadOf = { homeAhead[it] },
        onKeepAtHome = if (container.homeDownloads.available) {
            { id, count -> container.homeAhead.choose(id, count, "the group's menu") }
        } else {
            null
        },
        liveRadioGroup = liveRadio,
        onTune = rememberTuneAsk(container),
        onShuffled = { entries, what, startAtRandom ->
            container.randomStarts.assign(entries.map { it.item.item }, what, startAtRandom)
        },
    )
}

@Composable
private fun EmptyQueue() = EmptyState(
    icon = Icons.AutoMirrored.Filled.QueueMusic,
    headline = stringResource(R.string.queue_empty_headline),
    supportingText = stringResource(R.string.queue_empty),
)

private suspend fun pulled(resources: Resources, container: AppContainer, groupId: String): String {
    val report = container.newUploads.check("the group's menu", onlyGroup = groupId)
    return when {
        report.added > 0 -> resources.getQuantityString(R.plurals.queue_pulled_new, report.added, report.added)
        report.unwatched.isNotEmpty() -> resources.getString(R.string.queue_pull_unwatched)
        report.failed.isNotEmpty() -> resources.getString(R.string.queue_pull_failed, report.failed.joinToString())
        else -> resources.getString(R.string.queue_pull_nothing)
    }
}
