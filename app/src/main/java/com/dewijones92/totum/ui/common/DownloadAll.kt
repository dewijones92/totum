package com.dewijones92.totum.ui.common

import android.content.res.Resources
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.CopyPlace
import com.dewijones92.totum.domain.OfflineCount
import com.dewijones92.totum.downloads.CollectionDownloads
import com.dewijones92.totum.downloads.WholeList
import com.dewijones92.totum.ui.music.MusicButton

const val DOWNLOAD_ALL_TAG: String = "download-all"
const val OFFLINE_LINE_TAG: String = "offline-line"

fun offlineText(resources: Resources, offline: OfflineCount, moreToRead: Boolean = false): String =
    offlineLine(resources, offline, moreToRead).text

/** How much of a collection is on this device, in the look a copy that is here has everywhere. */
internal fun offlineLine(resources: Resources, offline: OfflineCount, moreToRead: Boolean = false): KeptLine {
    val here = when {
        moreToRead -> resources.getString(R.string.offline_on_phone_so_far, offline.downloaded, offline.total)
        offline.complete && offline.cannot == 0 ->
            resources.getQuantityString(R.plurals.offline_all, offline.total, offline.total)
        else -> resources.getString(R.string.offline_on_phone, offline.downloaded, offline.total)
    }
    val rest = listOfNotNull(
        offline.inProgress.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.offline_coming, it, it) },
        offline.cannot.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.online_only_count, it, it) },
    ).joinToString(FACT_SEPARATOR)
    val look = if (offline.downloaded > 0) KeptLook.HERE else KeptLook.QUIET
    return KeptLine(here, CopyPlace.PHONE, look, rest)
}

fun wholeListText(resources: Resources, whole: WholeList): String = listOfNotNull(
    offlineText(resources, whole.offline, moreToRead = whole.cutShort),
    resources.getString(R.string.offline_cut_short).takeIf { whole.cutShort },
).joinToString("\n")

@Composable
fun OfflineLine(offline: OfflineCount, moreToRead: Boolean = false) {
    if (offline.total == 0) return
    Text(
        text = offlineLine(LocalResources.current, offline, moreToRead).styled(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag(OFFLINE_LINE_TAG),
    )
}

internal fun downloadAllLabel(offline: OfflineCount, songsOnly: Boolean, moreToRead: Boolean): Int = when {
    offline.missing > 0 || moreToRead -> if (songsOnly) R.string.music_download_album else R.string.download_all
    offline.inProgress > 0 -> R.string.download_all_coming
    offline.complete -> R.string.download_all_here
    else -> R.string.download_all_cannot
}

internal fun downloadAllButton(
    offline: OfflineCount,
    songsOnly: Boolean,
    moreToRead: Boolean = false,
    onClick: () -> Unit,
): MusicButton? = MusicButton(
    labelRes = downloadAllLabel(offline, songsOnly, moreToRead),
    icon = Icons.Outlined.Download,
    enabled = offline.missing > 0 || moreToRead,
    tag = DOWNLOAD_ALL_TAG,
    onClick = onClick,
).takeIf { offline.total > 0 }

@Composable
fun CollectionDownloadAsk(collections: CollectionDownloads) {
    val resources = LocalResources.current
    val offers = LocalSnackbarOffers.current
    LaunchedEffect(collections, offers) {
        collections.nothingToFetch.collect { said ->
            offers?.offer(nothingToFetchText(resources, said), null, "download", SnackbarDuration.Long)
        }
    }
    val asking by collections.confirming.collectAsStateWithLifecycle()
    val ask = asking ?: return
    HoldToConfirmDialog(
        texts = confirmTexts(resources, ask),
        onYes = { collections.confirm(ask) },
        onNo = collections::dismiss,
    )
}

private fun confirmTexts(resources: Resources, ask: CollectionDownloads.Confirm): HoldToConfirmTexts {
    val count = ask.items.size
    val body = if (ask.songsOnly) R.plurals.album_download_confirm else R.plurals.collection_confirm
    return HoldToConfirmTexts(
        title = null,
        body = listOfNotNull(
            resources.getQuantityString(body, count, count, ask.title),
            wholeListText(resources, ask.whole),
            resources.getString(R.string.collection_confirm_home).takeIf { ask.goesHome },
        ).joinToString("\n"),
        yes = resources.getString(if (ask.songsOnly) R.string.music_download_album else R.string.download_all),
        hint = resources.getString(R.string.hold_to_download),
        no = resources.getString(R.string.group_download_no),
    )
}

internal fun nothingToFetchText(resources: Resources, said: CollectionDownloads.NothingToFetch): String {
    val (offline, cutShort) = said.whole
    return when {
        cutShort && offline.total == 0 -> resources.getString(R.string.collection_unread, said.title)
        cutShort ->
            resources.getQuantityString(R.plurals.collection_part_here, offline.total, said.title, offline.total)
        offline.total == 0 -> resources.getString(R.string.collection_empty, said.title)
        offline.inProgress > 0 -> resources.getString(R.string.collection_all_coming, said.title)
        offline.complete -> resources.getString(R.string.collection_all_here, said.title)
        else -> resources.getString(R.string.collection_none_can, said.title)
    }
}
