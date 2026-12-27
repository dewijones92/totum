package com.dewijones92.totum.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material.icons.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.pins.Pin

internal data class PlayedSheetActions(val markPlayed: Boolean, val markUnplayed: Boolean) {
    companion object {
        fun forState(state: PlayState): PlayedSheetActions = when (state) {
            PlayState.Unplayed -> PlayedSheetActions(markPlayed = true, markUnplayed = false)
            is PlayState.InProgress -> PlayedSheetActions(markPlayed = true, markUnplayed = true)
            PlayState.Played -> PlayedSheetActions(markPlayed = false, markUnplayed = true)
        }

        fun forStates(states: Collection<PlayState>): PlayedSheetActions {
            if (states.isEmpty()) return PlayedSheetActions(markPlayed = true, markUnplayed = false)
            return PlayedSheetActions(
                markPlayed = states.any { it !is PlayState.Played },
                markUnplayed = states.any { it != PlayState.Unplayed },
            )
        }
    }
}

/**
 * The actions for one media item, in a Material 3 bottom sheet.
 *
 * Lives here rather than inside `MediaItemRow` because the **full player** shows the same
 * sheet for whatever is playing. Dewi's requirement is that the player offer everything a
 * long-press does and never less — sharing the one composable is what makes that true by
 * construction, instead of two lists that drift.
 */
/**
 * Long-press / overflow action sheet — a Material 3 bottom sheet of the actions
 * available for the row (what apps like YouTube use). Only non-null actions show.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("CyclomaticComplexMethod")
@Composable
internal fun ActionSheet(
    title: String,
    onPlayInsteadOfCurrent: (() -> Unit)?,
    onPlayNext: (() -> Unit)?,
    onAddToQueue: (() -> Unit)?,
    onAddToPlaylist: (() -> Unit)?,
    onRemoveFromPlaylist: (() -> Unit)?,
    /** Queue-only: drop this entry from the up-next order. Undo is the caller's business. */
    onRemoveFromQueue: (() -> Unit)?,
    onPeek: (() -> Unit)?,
    onDownloadVideo: (() -> Unit)?,
    onDownload: (() -> Unit)?,
    /**
     * Deletes the copy on disk. Dewi, 2026-09-20: *"in the 'download' section in the app it has
     * said I have used lots of space on my phone … give option to delete file on each item"* — the
     * capability was there, but the only way to reach it was a green tick in the trailing position
     * whose whole appearance says "downloaded", not "tap me to free 300MB". A destructive action
     * that can only be found by guessing is not offered.
     */
    onDeleteDownload: (() -> Unit)?,
    onSwitchMode: (() -> Unit)?,
    audioMode: Boolean,
    onGoToSource: (() -> Unit)?,
    /** Which pillar the item's maker belongs to — decides both the label and the glyph of "go to". */
    sourcePillar: MediaKind,
    onMoveToTop: (() -> Unit)?,
    onMoveToBottom: (() -> Unit)?,
    onSetPlayed: ((Boolean) -> Unit)?,
    playedActions: PlayedSheetActions,
    onDismiss: () -> Unit,
    extras: SheetExtras = SheetExtras(),
    onPutInOrderFromHere: (() -> Unit)? = null,
    onPlayingAfterThis: (() -> Unit)? = null,
) {
    val pins = LocalPins.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Fully expanded, and scrollable. This sheet can hold thirteen actions and a two-line
        // title: at 1080x2400 "Go to channel" already sat on the very bottom edge, and adding
        // "Delete downloaded file" put the tail off a shorter phone entirely — unreachable, with
        // nothing to suggest anything was missing. CI found it on a smaller emulator than this
        // laptop's, reproduced here at 1080x1920 @ 480dpi.
        //
        // The partially-expanded state is the half that matters: it offsets the whole sheet
        // rather than constraining its content, so the inner scroll had nothing to scroll and
        // the rows below the fold were simply gone.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            SheetAction(onPlayInsteadOfCurrent, Icons.Filled.PlayCircle, R.string.queue_play_instead, onDismiss)
            PlayOnSheetAction(extras.item, onDismiss)
            SheetAction(onPlayNext, Icons.AutoMirrored.Filled.PlaylistPlay, R.string.queue_play_next, onDismiss)
            SheetAction(onAddToQueue, Icons.AutoMirrored.Filled.QueueMusic, R.string.queue_add, onDismiss)
            SheetAction(onAddToPlaylist, Icons.AutoMirrored.Filled.PlaylistAdd, R.string.playlist_add_to, onDismiss)
            SheetAction(onRemoveFromPlaylist, Icons.Filled.Delete, R.string.playlist_remove_from, onDismiss)
            SheetAction(onRemoveFromQueue, Icons.Filled.Delete, R.string.queue_remove, onDismiss)
            SheetAction(onPeek, Icons.Outlined.Visibility, R.string.queue_peek, onDismiss)
            SheetAction(extras.onStartRadio, Icons.Outlined.Radio, R.string.music_start_radio, onDismiss)
            SheetAction(extras.onStartDiscover, Icons.Outlined.TravelExplore, R.string.music_start_discover, onDismiss)
            StarAction(extras.item, onDismiss)
            SpoilerShieldActions(extras.item, sourcePillar, onDismiss)
            StarListAction(extras.starList, title, onDismiss)
            SheetAction(notForMeActionOf(extras), Icons.Outlined.ThumbDown, R.string.not_for_me, onDismiss)
            ShareSheetActions(extras.item, extras.onShareList, onDismiss)
            PinSheetActions(pins, extras.pin, onDismiss)
            extras.item?.let { DetailsSection(it) }
            SheetAction(
                onDownload,
                Icons.Outlined.Download,
                extras.item?.let { downloadLabel(it, LocalItemActions.current?.downloadChoice, sourcePillar) }
                    ?: R.string.download,
                onDismiss,
            )
            SheetAction(onDownloadVideo, Icons.Outlined.Download, R.string.download_video, onDismiss)
            val alsoAtHome = extras.item?.id?.let { homeJobOf(it) } != null
            SheetAction(
                onDeleteDownload,
                Icons.Outlined.Delete,
                if (alsoAtHome) R.string.home_delete_both else R.string.download_delete,
                onDismiss,
            )
            CancelDownloadAction(extras.item?.id, onDismiss)
            DownloadLockAction(extras.item?.id?.takeIf { onDeleteDownload != null }, onDismiss)
            HomeDownloadActions(extras.item, onDismiss)
            SheetAction(
                onSwitchMode,
                if (audioMode) Icons.Outlined.SmartDisplay else Icons.Outlined.Headphones,
                if (audioMode) R.string.play_with_video else R.string.play_audio_only,
                onDismiss,
            )
            QueueOrderSheetActions(onMoveToTop, onMoveToBottom, onPutInOrderFromHere, onPlayingAfterThis, onDismiss)
            SheetAction(
                onGoToSource,
                if (extras.music) Icons.Outlined.Person else pillarIcon(sourcePillar),
                if (extras.music) R.string.go_to_artist else goToSourceLabelRes(sourcePillar),
                onDismiss,
            )
            SheetAction(
                extras.item?.let { LocalItemActions.current?.addToGroup(it) },
                Icons.Outlined.GroupAdd,
                if (sourcePillar == MediaKind.VIDEO) R.string.group_add_channel else R.string.group_add_show,
                onDismiss,
            )
            SheetAction(extras.onGoToAlbum, Icons.Outlined.Album, R.string.go_to_album, onDismiss)
            PlayedSheetRows(onSetPlayed, playedActions, onDismiss)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PlayedSheetRows(
    onSetPlayed: ((Boolean) -> Unit)?,
    playedActions: PlayedSheetActions,
    onDismiss: () -> Unit,
) {
    if (onSetPlayed == null) return
    if (playedActions.markPlayed) {
        SheetAction({ onSetPlayed(true) }, Icons.Outlined.CheckCircle, R.string.mark_played, onDismiss)
    }
    if (playedActions.markUnplayed) {
        SheetAction({ onSetPlayed(false) }, Icons.Outlined.RadioButtonUnchecked, R.string.mark_unplayed, onDismiss)
    }
}

@Composable
private fun QueueOrderSheetActions(
    onMoveToTop: (() -> Unit)?,
    onMoveToBottom: (() -> Unit)?,
    onPutInOrderFromHere: (() -> Unit)?,
    onPlayingAfterThis: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    SheetAction(onMoveToTop, Icons.Filled.VerticalAlignTop, R.string.queue_move_to_top, onDismiss)
    SheetAction(onMoveToBottom, Icons.Filled.VerticalAlignBottom, R.string.queue_move_to_bottom, onDismiss)
    SheetAction(onPlayingAfterThis, Icons.Filled.SwapVert, R.string.queue_playing_after_this, onDismiss)
    SheetAction(onPutInOrderFromHere, Icons.Filled.FormatListNumbered, R.string.queue_put_in_order_from_here, onDismiss)
}

@Composable
private fun notForMeActionOf(extras: SheetExtras): (() -> Unit)? =
    extras.item?.let { LocalItemActions.current?.notForMe(it) } ?: extras.onNotForMeList

@Composable
private fun ShareSheetActions(item: MediaItem?, onShareList: (() -> Unit)?, onDismiss: () -> Unit) {
    SheetAction(onShareList, Icons.Outlined.Share, R.string.share_list, onDismiss)
    val actions = LocalItemActions.current ?: return
    val share = remember(item?.id, actions) { item?.let(actions::share) }
    val copyLink = remember(item?.id, actions) { item?.let(actions::copyLink) }
    SheetAction(share, Icons.Outlined.Share, R.string.share_item, onDismiss)
    SheetAction(copyLink, Icons.Outlined.Link, R.string.copy_link, onDismiss)
    val sendToPhone = remember(item?.id, actions) { item?.let { actions.sendToPhone(it.title, listOf(it)) } }
    SheetAction(sendToPhone, Icons.Outlined.PhoneAndroid, R.string.send_to_phone, onDismiss)
}

internal const val SHEET_REARRANGE_TAG = "sheet-rearrange-pins"

@Composable
private fun PinSheetActions(pins: PinActions?, pin: Pin?, onDismiss: () -> Unit) {
    if (pins == null || pin == null) return
    val pinned = pins.isPinned(pin.key)
    SheetAction(
        { pins.toggle(pin) },
        if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
        if (pinned) R.string.pin_unpin else R.string.pin_pin,
        onDismiss,
    )
    SheetAction(
        { pins.rearrange("item menu") }.takeIf { pins.canRearrange(pin.key) },
        Icons.Filled.SwapVert,
        R.string.pin_rearrange,
        onDismiss,
        SHEET_REARRANGE_TAG,
    )
    SheetAction({ pins.addToHomeScreen(pin) }, Icons.Outlined.AddToHomeScreen, R.string.pin_home, onDismiss)
}

@Composable
internal fun SheetAction(
    action: (() -> Unit)?,
    icon: ImageVector,
    labelRes: Int,
    onDismiss: () -> Unit,
    tag: String? = null,
) {
    action?.let {
        SheetRow(icon, stringResource(labelRes), tag) {
            onDismiss()
            it()
        }
    }
}

@Composable
internal fun SheetRow(icon: ImageVector, label: String, tag: String?, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .let { modifier -> tag?.let { modifier.testTag(it) } ?: modifier }
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.padding(end = 24.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** "Go to channel" for a video, "Go to podcast" for an episode — the same rule the badge uses. */
internal fun goToSourceLabelRes(pillar: MediaKind): Int = when (pillar) {
    MediaKind.VIDEO -> R.string.go_to_channel
    MediaKind.PODCAST -> R.string.go_to_podcast
}
