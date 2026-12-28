package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.canBeDownloaded
import com.dewijones92.totum.domain.isKaraoke
import com.dewijones92.totum.domain.offersDownloadChoice
import com.dewijones92.totum.domain.offersListenAndWatch
import com.dewijones92.totum.domain.pillar
import com.dewijones92.totum.music.discoverSeed

/**
 * The long-press menu for an item, built entirely from the app-wide capabilities —
 * [LocalItemActions], [LocalPlayStates] and [LocalDownloadStates].
 *
 * Anywhere that isn't a list can show the same menu by calling this: the full player and
 * the shorts reel both do. Without it each such surface assembled [ActionSheet]'s
 * seventeen arguments itself, which is how surfaces ended up offering different subsets
 * of the same actions — the shorts reel offered none at all.
 *
 * Renders nothing where no actions are provided (previews, tests).
 */
@Composable
internal fun ItemActionSheet(
    item: MediaItem,
    onDismiss: () -> Unit,
    pillar: MediaKind = item.pillar,
    queued: QueuedRowActions? = null,
    inGroup: RowGroup? = null,
) {
    val actions = LocalItemActions.current ?: return
    val readyAhead = LocalReadyAhead.current
    LaunchedEffect(item.id) { readyAhead(item) }
    val local = downloadStateOf(item.id)
    val video = item.offersDownloadChoice(pillar)
    ActionSheet(
        title = item.face().title,
        onPlayInsteadOfCurrent = queued?.onPlayInstead,
        onPlayNext = { actions.queue(listOf(item), next = true) },
        onAddToQueue = { actions.queue(listOf(item), next = false) }.takeIf { queued == null },
        onAddToPlaylist = { actions.addToPlaylist(listOf(item)) },
        // All three belong to a list that has an index or a membership; nothing here has one.
        onRemoveFromPlaylist = null,
        onRemoveFromQueue = queued?.onRemove,
        onPeek = { actions.peek(item) },
        onDownloadVideo = { actions.chooseDownload(item, pillar, askAnyway = false, videoOnly = true) }
            .takeIf { video && local !is DownloadState.Downloading && local.mayStillGetThePicture() },
        onDownload = { actions.chooseDownload(item, pillar, askAnyway = false) }
            .takeIf {
                item.canBeDownloaded && local !is DownloadState.Downloaded && local !is DownloadState.Downloading
            },
        onDeleteDownload = { actions.deleteDownload(item.id) }.takeIf { local is DownloadState.Downloaded },
        onSwitchMode = { actions.switchMode(item) }.takeIf { item.offersListenAndWatch(pillar) && !item.isKaraoke },
        audioMode = actions.audioModeFor(item.id),
        onGoToSource = actions.sourceLink(item),
        sourcePillar = pillar,
        onMoveToTop = queued?.onMoveToTop,
        onMoveToBottom = queued?.onMoveToBottom,
        onPlayingAfterThis = queued?.onPlayingAfterThis,
        onSetPlayed = { played -> actions.setPlayed(item.id, played) },
        playedActions = PlayedSheetActions.forState(playStateOf(item.id)),
        onDismiss = onDismiss,
        extras = sheetExtrasFor(
            item,
            onStartRadio = LocalStartRadio.current?.takeIf { item.canStartRadio }
                ?.let { start -> { start(item) } },
            onStartDiscover = LocalStartDiscover.current?.takeIf { item.discoverSeed() != null }
                ?.let { start -> { start(item) } },
        ).copy(group = inGroup),
    )
}

internal class QueuedRowActions(
    val onRemove: () -> Unit,
    val onMoveToTop: (() -> Unit)?,
    val onMoveToBottom: (() -> Unit)?,
    val onPlayInstead: (() -> Unit)? = null,
    val onPlayingAfterThis: (() -> Unit)? = null,
)

private fun DownloadState.mayStillGetThePicture(): Boolean = (this as? DownloadState.Downloaded)?.audioOnly != false
