package com.dewijones92.totum.ui.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.canBeDownloaded
import com.dewijones92.totum.domain.isOnThisPhone
import com.dewijones92.totum.domain.phoneFileForThePi
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.downloads.home.HomeDownloads

internal val LocalHomeDownloads = staticCompositionLocalOf<HomeDownloads?> { null }

@Composable
internal fun CancelDownloadAction(id: MediaItemId?, onDismiss: () -> Unit) {
    val actions = LocalItemActions.current ?: return
    id ?: return
    val label = copyOffers(downloadStateOf(id), homeJobOf(id)).cancel ?: return
    SheetAction(
        {
            Diag.log("download", "dewidebug ${id.value} item menu: cancel the running download")
            actions.cancelDownload(id, "the item menu")
        },
        Icons.Outlined.Close,
        label,
        onDismiss,
    )
}

@Composable
private fun PhoneFileHomeAction(item: MediaItem, home: HomeDownloads, onDismiss: () -> Unit) {
    val playable = item.toPlayableOrNull()
    val onThePi = playable?.phoneFileForThePi() ?: return
    if (!home.available || homeJobOf(onThePi.playable.item.id) != null) return
    SheetAction(
        { home.sendPhoneFile(playable) },
        Icons.Outlined.Home,
        R.string.home_copy_to_home,
        onDismiss,
    )
}

@Composable
internal fun HomeDownloadActions(item: MediaItem?, onDismiss: () -> Unit) {
    val home = LocalHomeDownloads.current ?: return
    val id = item?.id ?: return
    if (item.isOnThisPhone) {
        PhoneFileHomeAction(item, home, onDismiss)
        return
    }
    if (!item.canBeDownloaded) return
    val local = downloadStateOf(id)
    val anyJob = homeJobOf(id)
    if (anyJob == null && local is DownloadState.Downloaded && home.available) {
        SheetAction(
            { home.sendFromPhone(id, move = false) },
            Icons.Outlined.Home,
            R.string.home_copy_to_home,
            onDismiss
        )
        SheetAction(
            { home.sendFromPhone(id, move = true) }.takeIf { !isDownloadLocked(id) },
            Icons.Outlined.Home,
            R.string.home_move_to_home,
            onDismiss,
        )
        return
    }
    val job = anyJob?.takeIf { it.state == HomeJobState.DONE } ?: return
    val onPhone = local is DownloadState.Downloaded
    SheetAction(
        { home.copyNow(id) }.takeIf { HomeRow.offers(job, local).copyNow },
        Icons.Outlined.Download,
        R.string.home_copy_now,
        onDismiss,
    )
    SheetAction(
        { home.moveToPhone(id) }.takeIf { HomeRow.offers(job, local).copyNow },
        Icons.Outlined.Download,
        R.string.home_move_to_phone,
        onDismiss,
    )
    SheetAction(
        {
            home.deleteOnPhoneOnly(id)
        }.takeIf { onPhone },
        Icons.Outlined.DeleteOutline,
        R.string.home_delete_phone_only,
        onDismiss
    )
    SheetAction(
        { home.cancel(id) },
        Icons.Outlined.Home,
        if (onPhone) R.string.home_delete_home_only else R.string.home_delete_at_home,
        onDismiss,
    )
}
