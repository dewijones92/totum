package com.dewijones92.totum.ui.common

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.HomeFileIds
import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.isOnThisPhone
import com.dewijones92.totum.domain.offersDownloadChoice
import com.dewijones92.totum.domain.offersListenAndWatch
import com.dewijones92.totum.domain.opensExternally
import com.dewijones92.totum.domain.withArtworkFrom
import com.dewijones92.totum.music.discoverSeed

/**
 * 16:9, and bigger than it was. Square podcast art centre-crops into it cleanly.
 *
 * 96x54 was a correct aspect ratio at a size that made every thumbnail a stamp — the artwork is the
 * fastest thing to recognise in a list and it was the smallest thing in the row. 120x68 is close to
 * what YouTube and Pocket Casts use, and the ratio is kept exactly so nothing is cropped.
 */
private val THUMBNAIL_SIZE = DpSize(width = 128.dp, height = 72.dp)
/** A file of another device: shown, but not to be tapped. */
private const val ELSEWHERE_ALPHA = 0.5f

private val UNPLAYED_DOT = 12.dp

/**
 * One media item in a list — used identically for podcast episodes and any
 * other [MediaItem]. Tapping the row plays it; the leading [MediaThumbnail]
 * shows its artwork; the trailing control reflects and drives its offline
 * [DownloadState]. Long-press (or the ⋮) opens a bottom sheet of its actions.
 *
 * Every row states what it is: its [pillar], whether it's held offline, and its
 * [playState]. [pillar] is required rather than inferred — mixed lists know it from
 * the item's `PlayHandle` and single-pillar screens know it outright, so guessing from
 * a URL would be both lossy and unnecessary.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaItemRow(
    item: MediaItem,
    /**
     * The facts under the title, **one line each** — see [mediaItemFacts].
     *
     * A list rather than a string because a single line capped at `maxLines = 1` is what made the
     * view count and the date disappear behind an ellipsis on a real phone (Dewi, 2026-08-15).
     * Callers with something extra to say (a file size, an offline warning) append it as another
     * line rather than splicing it into a sentence that then truncates. Nothing truncates any more
     * — every line here wraps — but one fact per line is still how they are meant to be read.
     */
    subtitleLines: List<String>,
    pillar: MediaKind,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Default to the app-wide capability like every other action — these two were the ONLY callbacks
     * without a default, so three screens passed `{}` and drew a download control that did nothing
     * (Related, Notifications, Search). Full media, as a screen's own Download tap fetches; the
     * action sheet's "Download video" covers upgrading an audio-only copy.
     */
    onDownload: (() -> Unit)? = LocalItemActions.current.takeUnless { item.isOnThisPhone }
        .bind { chooseDownload(item, pillar, askAnyway = false) },
    onDeleteDownload: (() -> Unit)? = LocalItemActions.current.takeUnless { item.isOnThisPhone }
        .bind { deleteDownload(item.id) },
    /** Defaults to the app-wide offline state, so no screen has to plumb it. */
    downloadState: DownloadState = downloadStateOf(item.id),
    // Everything an item can do defaults to the app-wide capability. A screen has to work
    // to REMOVE an action, never to remember one. Only genuinely contextual actions
    // (remove-from-playlist, move-within-queue) stay null, because they only exist somewhere.
    onPlayNext: (() -> Unit)? = LocalItemActions.current.bind { queue(listOf(item), next = true) },
    onAddToQueue: (() -> Unit)? = LocalItemActions.current.bind { queue(listOf(item), next = false) },
    onAddToPlaylist: (() -> Unit)? = LocalItemActions.current.bind { addToPlaylist(listOf(item)) },
    onRemoveFromPlaylist: (() -> Unit)? = null,
    /**
     * Queue-only: drop this entry from the up-next order. Null everywhere else, like the move
     * actions — the queue is the only list an entry can be removed from by position.
     */
    onRemoveFromQueue: (() -> Unit)? = null,
    onPlayInsteadOfCurrent: (() -> Unit)? = null,
    onPeek: (() -> Unit)? = LocalItemActions.current.bind { peek(item) },
    /**
     * Offered when the row's local copy is audio only (what the queue fetches
     * automatically): the tick already means "offline", so without this there'd be no
     * way left to ask for the picture too.
     */
    onDownloadVideo: (() -> Unit)? = LocalItemActions.current
        .takeIf { item.offersDownloadChoice(pillar) && !item.isOnThisPhone }
        .bind { chooseDownload(item, pillar, askAnyway = false, videoOnly = true) },
    /** Switches between listening and watching (and sets the mode); anything with a picture. */
    onSwitchMode: (() -> Unit)? =
        LocalItemActions.current.takeIf { item.offersListenAndWatch(pillar) }.bind { switchMode(item) },
    /** True when the mode is audio, so the action reads "Watch with video" instead. */
    audioMode: Boolean = LocalItemActions.current?.audioMode == true,
    /** Defaults to the app-wide play state, so no screen has to plumb it. */
    playState: PlayState = playStateOf(item.id),
    /** Marks the item played or unplayed by hand — AntennaPod's most-used action. */
    onSetPlayed: ((Boolean) -> Unit)? = LocalSetPlayed.current?.let { set -> { played -> set(item.id, played) } },
    /** Queue-only: jump this entry to the front / back of the up-next order. */
    onMoveToTop: (() -> Unit)? = null,
    onMoveToBottom: (() -> Unit)? = null,
    onGoToSource: (() -> Unit)? =
        LocalItemActions.current?.sourceLink(item),
    /** Label for [onGoToSource] — the host knows its pillar ("channel" vs "podcast"). */
    /**
     * Replaces the download control for rows whose trailing affordances are about
     * something else — the queue's reorder/remove buttons, for instance.
     */
    trailing: (@Composable () -> Unit)? = null,
    /**
     * The row's background: its pillar's wash with the played wash over it, which is what every list
     * wants; a screen with a second state worth colouring passes [rowTint] with it, so there is still
     * exactly one thing painting a background.
     */
    tint: Color = rowTint(pillar, playState),
    cardInset: Dp = ROW_CARD_MARGIN_H,
    followMark: FollowMarkSpec? = LocalRowFollowing.current?.markFor(item, pillar),
    onStartRadio: (() -> Unit)? =
        LocalStartRadio.current?.takeIf { item.contentKind == MediaContentKind.MUSIC }?.let { start ->
            {
                start(
                    item
                )
            }
        },
    onStartDiscover: (() -> Unit)? =
        LocalStartDiscover.current?.takeIf { item.discoverSeed() != null }?.let { start -> { start(item) } },
    /** Queue-only: starts "put in order" with this row numbered 1. */
    onPutInOrderFromHere: (() -> Unit)? = null,
    /** Queue-only: moves what is playing to just after this row. */
    onPlayingAfterThis: (() -> Unit)? = null,
    /** Drawn over the artwork, for a state that belongs to the row (the queue's order number). */
    thumbnailOverlay: (@Composable BoxScope.() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    onLongPressLabel: String? = null,
) {
    var showSheet by remember { mutableStateOf(false) }
    val external = item.opensExternally
    val elsewhere = fileElsewhere(item.id) != null
    val opens = !elsewhere && (item.mediaUrl != null || item.isOnThisPhone || HomeFileIds.kindOf(item.id.value) != null)
    val playNext = onPlayNext.takeUnless { external || elsewhere }
    val addToQueue = onAddToQueue.takeUnless { external || elsewhere }
    val peek = onPeek.takeUnless { external || elsewhere }
    val switchMode = onSwitchMode.takeUnless { external || elsewhere }
    val download = onDownload.takeUnless { external || elsewhere }
    val deleteDownload = onDeleteDownload.takeUnless { external }
    val downloadVideo = onDownloadVideo.takeUnless { external }.onlyWhenAudioOnly(downloadState)
    val sheetDownload = download.onlyWhenTheControlIsTaken(trailing, downloadState)
    val sheetDeleteDownload = deleteDownload.onlyWhenDownloaded(downloadState)
    val hasMenu = listOfNotNull(
        onPlayInsteadOfCurrent, playNext, addToQueue, onAddToPlaylist, onRemoveFromPlaylist, onRemoveFromQueue,
        peek, onStartRadio, onStartDiscover,
        downloadVideo, sheetDownload, sheetDeleteDownload, onGoToSource, onSetPlayed, onMoveToTop, onMoveToBottom,
        onPutInOrderFromHere, onPlayingAfterThis,
    ).isNotEmpty()
    val id = item.id.value
    val face = item.rowFace()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            // Under the click, so the ripple still draws on top of it.
            .rowCard(tint.orSelected(id), MaterialTheme.shapes.large, cardInset)
            .selectableClicks(
                id = id,
                enabled = opens || hasMenu || onLongPress != null,
                onClick = { if (opens) onPlay() },
                onLongClick = onLongPress ?: if (hasMenu) ({ showSheet = true }) else null,
                onLongClickLabel = onLongPressLabel.takeIf { onLongPress != null },
            )
            // Tighter vertically than horizontally: 16dp all round made every row a third taller
            // than its artwork needed.
            .padding(start = 10.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Box(Modifier.alpha(if (elsewhere) ELSEWHERE_ALPHA else 1f)) {
            ArtworkWithProgress(item, face, playState, THUMBNAIL_SIZE, overlay = thumbnailOverlay)
        }
        Spacer(Modifier.width(12.dp))
        TitleAndSubtitle(item, face, subtitleLines, pillar, playState, downloadState, followMark, Modifier.weight(1f))
        RowEnd(id, face.title, hasMenu, { showSheet = true }) {
            TrailingControl(trailing, downloadState, download, deleteDownload, item, pillar)
        }
    }
    if (showSheet) {
        val readyAhead = LocalReadyAhead.current
        LaunchedEffect(item.id) { readyAhead(item) }
        ActionSheet(
            title = face.title,
            onPlayInsteadOfCurrent = onPlayInsteadOfCurrent,
            onPlayNext = playNext,
            onAddToQueue = addToQueue,
            onAddToPlaylist = onAddToPlaylist,
            onRemoveFromPlaylist = onRemoveFromPlaylist,
            onRemoveFromQueue = onRemoveFromQueue,
            onPeek = peek,
            onDownloadVideo = downloadVideo,
            onDownload = sheetDownload,
            onDeleteDownload = sheetDeleteDownload,
            onSwitchMode = switchMode,
            audioMode = audioMode,
            onGoToSource = onGoToSource,
            sourcePillar = pillar,
            onMoveToTop = onMoveToTop,
            onMoveToBottom = onMoveToBottom,
            onSetPlayed = onSetPlayed,
            played = playState.isPlayed,
            onDismiss = { showSheet = false },
            extras = sheetExtrasFor(item, onStartRadio, onStartDiscover),
            onPutInOrderFromHere = onPutInOrderFromHere,
            onPlayingAfterThis = onPlayingAfterThis,
        )
    }
}

@Composable
private fun RowEnd(id: String, title: String, hasMenu: Boolean, onMenu: () -> Unit, trailing: @Composable () -> Unit) {
    if (isSelecting()) {
        SelectionCheckbox(id, title)
        return
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (hasMenu) {
            IconButton(onClick = onMenu) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.queue_menu))
            }
        }
        trailing()
    }
}

/** "Download the video too" only makes sense once the local copy is audio-only. */
private fun (() -> Unit)?.onlyWhenAudioOnly(state: DownloadState): (() -> Unit)? =
    this?.takeIf { (state as? DownloadState.Downloaded)?.audioOnly == true }

/**
 * Rows that replace the download control with something else (the queue's drag handle) would
 * otherwise have no way to (re)try a download at all — which matters precisely when an automatic
 * fetch failed. So the action moves into the menu exactly when the control has been taken.
 */
private fun (() -> Unit)?.onlyWhenTheControlIsTaken(
    trailing: (@Composable () -> Unit)?,
    state: DownloadState,
): (() -> Unit)? = this?.takeIf {
    trailing != null && state !is DownloadState.Downloaded && state !is DownloadState.Downloading
}

/**
 * Named in the menu as well as drawn as the trailing tick. The tick both REPORTS "downloaded" and
 * DELETES on tap, so the only affordance for freeing space looked like a status light (Dewi,
 * 2026-09-20). Offered on every row that has a copy, including the queue's, whose trailing slot is
 * the drag handle and so had no delete at all.
 */
private fun (() -> Unit)?.onlyWhenDownloaded(state: DownloadState): (() -> Unit)? =
    this?.takeIf { state is DownloadState.Downloaded }

/**
 * The artwork with a progress sliver beneath it, so "you are here" needs no words. The rows and the cards
 * share it; [roomForProgress] keeps the sliver's height free when there is none, for cards side by side.
 */
@Composable
internal fun ArtworkWithProgress(
    item: MediaItem,
    face: ItemFace,
    playState: PlayState,
    size: DpSize,
    roomForProgress: Boolean = false,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
) {
    val live = liveNow(item.id, item.contentKind)
    val drawsProgress = !live && (playState as? PlayState.InProgress)?.fraction != null
    Column {
        Box {
            MediaThumbnail(
                url = item.withArtworkFrom(LocalSourceArtwork.current).thumbnailUrl,
                contentDescription = face.title,
                modifier = Modifier.size(size),
                durationLabel = item.lengthChipLabel(face),
                blurred = face.blurThumbnail,
            )
            if (playState == PlayState.Unplayed) UnplayedDot(Modifier.align(Alignment.TopStart).padding(6.dp))
            overlay?.invoke(this)
        }
        if (drawsProgress) {
            PlayProgressSliver(playState, Modifier.width(size.width))
        } else if (roomForProgress) {
            Spacer(Modifier.height(PLAY_PROGRESS_ROOM))
        }
    }
}

@Composable
private fun TitleAndSubtitle(
    item: MediaItem,
    face: ItemFace,
    subtitleLines: List<String>,
    pillar: MediaKind,
    playState: PlayState,
    downloadState: DownloadState,
    followMark: FollowMarkSpec?,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        ItemBadges(item)
        Text(
            text = face.title,
            // titleSmall over bodyLarge: the title is the thing the eye lands on and it was set at
            // the same weight as the subtitle under it, so a row had no hierarchy at all.
            style = MaterialTheme.typography.titleSmall.let {
                if (playState == PlayState.Unplayed) it.copy(fontWeight = FontWeight.Bold) else it
            },
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.alpha(
                if (fileElsewhere(item.id) != null) ELSEWHERE_ALPHA else playedTitleAlpha(playState),
            ),
        )
        // One Text per fact, and nothing caps any of them: a line holds ONE fact and wraps if it
        // has to, so neither the view count nor the date can be swallowed by a long channel name —
        // which is what happened when all three shared a single capped line.
        FactLines(subtitleLines, followMark)
        MediaItemStatus(item, pillar, playState, downloadState, ShownOn.ROW, StatusRowSpacing)
        DeviceMarkBadge(item.id, Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun UnplayedDot(modifier: Modifier = Modifier) {
    val description = stringResource(R.string.status_unplayed)
    Box(
        modifier = modifier
            .size(UNPLAYED_DOT)
            .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            .padding(2.dp)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
            .semantics { contentDescription = description },
    )
}

/**
 * What a row needs to say about itself before you read the title: LIVE / SHORT, and
 * whether it is members-only. These are pills rather than subtitle text on purpose: they are read
 * BEFORE the title rather than after it, and "you cannot actually play this" belongs at the top of
 * a row rather than at the end of a sentence. (The original reason was that the subtitle truncated.
 * It no longer does — nothing in the app does — but the placement is still right.)
 */
@Composable
private fun ItemBadges(item: MediaItem) {
    val liveTag = liveTagFor(item.id, item.contentKind)?.let { liveTagLabel(it) to liveTagColor(it) }
    val kindLabel = when (item.contentKind) {
        MediaContentKind.SHORT -> stringResource(R.string.tag_short) to MaterialTheme.colorScheme.tertiary
        MediaContentKind.AUDIOBOOK -> stringResource(R.string.tag_audiobook) to MaterialTheme.colorScheme.primary
        MediaContentKind.STANDARD, MediaContentKind.MUSIC, MediaContentKind.LIVE, MediaContentKind.WAS_LIVE -> null
    }
    val members = if (item.membersOnly) {
        stringResource(R.string.tag_members_only) to MaterialTheme.colorScheme.secondary
    } else {
        null
    }
    val badges = listOfNotNull(liveTag ?: kindLabel, members)
    if (badges.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        badges.forEach { (label, color) -> TagBadge(label, color) }
    }
    Spacer(Modifier.height(2.dp))
}

/** The row's own control, or nothing when there is nothing behind it (a preview, a test). */
@Composable
private fun TrailingControl(
    trailing: (@Composable () -> Unit)?,
    downloadState: DownloadState,
    onDownload: (() -> Unit)?,
    onDeleteDownload: (() -> Unit)?,
    item: MediaItem,
    pillar: MediaKind,
) {
    val ask = LocalItemActions.current?.let { actions -> { actions.chooseDownload(item, pillar, askAnyway = true) } }
    when {
        trailing != null -> trailing()
        onDownload != null && onDeleteDownload != null -> DownloadControl(
            downloadState,
            onDownload,
            onDeleteDownload,
            ask,
            alsoAtHome = homeJobOf(item.id) != null,
            onCancel = LocalItemActions.current?.let { actions ->
                {
                    actions.cancelDownload(item.id, "the row's progress ring")
                }
            },
        )
    }
}

const val ROW_CANCEL_DOWNLOAD_TAG = "row-cancel-download"

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DownloadControl(
    state: DownloadState,
    onDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
    onAsk: (() -> Unit)?,
    alsoAtHome: Boolean,
    onCancel: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    when (state) {
        DownloadState.NotDownloaded, is DownloadState.Failed ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier
                    .size(DOWNLOAD_TARGET)
                    .combinedClickable(
                        role = Role.Button,
                        onLongClickLabel = stringResource(R.string.download_choose_again),
                        onLongClick = onAsk,
                        onClick = onDownload,
                    ),
            ) {
                Icon(Icons.Outlined.Download, contentDescription = stringResource(R.string.download))
            }
        is DownloadState.Downloading ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier
                    .size(DOWNLOAD_TARGET)
                    .clickable(
                        enabled = onCancel != null,
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.downloads_cancel),
                        onClick = { onCancel?.invoke() },
                    )
                    .testTag(ROW_CANCEL_DOWNLOAD_TAG),
            ) {
                CircularProgressIndicator(
                    progress = { state.fraction ?: 0f },
                    modifier = Modifier.size(20.dp),
                )
            }
        is DownloadState.Downloaded ->
            IconButton(onClick = onDeleteDownload, modifier = modifier) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = stringResource(
                        if (alsoAtHome) R.string.downloaded_delete_both else R.string.downloaded_delete
                    ),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
    }
}

val ROW_CARD_MARGIN_H = 12.dp
val ROW_CARD_MARGIN_V = 4.dp

fun Modifier.rowCard(tint: Color, shape: Shape, inset: Dp = ROW_CARD_MARGIN_H): Modifier = this
    .padding(horizontal = inset, vertical = ROW_CARD_MARGIN_V)
    .clip(shape)
    .background(tint)

private val DOWNLOAD_TARGET = 48.dp
