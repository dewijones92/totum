package com.dewijones92.totum.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.busy
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.pillar
import com.dewijones92.totum.ui.player.CopyPlace
import com.dewijones92.totum.ui.player.itemCopies
import com.dewijones92.totum.ui.player.rowText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun rememberCopyBytes(download: DownloadState): Long? {
    val path = (download as? DownloadState.Downloaded)?.localPath
    val bytes by produceState<Long?>(null, path) {
        value = path?.let { withContext(Dispatchers.IO) { File(it).length().takeIf { size -> size > 0 } } }
    }
    return bytes
}

@Composable
internal fun CopyLines(download: DownloadState, home: HomeJob?, modifier: Modifier = Modifier) {
    val copies = itemCopies(download, rememberCopyBytes(download), home)
    if (copies.isEmpty()) return
    Column(modifier) {
        copies.forEach { copy ->
            Text(
                text = copy.rowText(),
                style = MaterialTheme.typography.labelSmall,
                color = if (copy.place == CopyPlace.PI) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.testTag(if (copy.place == CopyPlace.PI) PI_COPY_TAG else PHONE_COPY_TAG),
            )
        }
    }
}

internal class CopyOffers(
    @param:StringRes val removeFromPhone: Int?,
    @param:StringRes val removeFromPi: Int?,
    @param:StringRes val download: Int?,
    @param:StringRes val cancel: Int? = null,
)

internal fun copyOffers(phone: DownloadState, home: HomeJob?): CopyOffers {
    val onPhone = phone is DownloadState.Downloaded
    val onPi = home?.state == HomeJobState.DONE
    return CopyOffers(
        removeFromPhone = when {
            !onPhone -> null
            onPi -> R.string.home_delete_phone_only
            else -> R.string.download_delete
        },
        removeFromPi = when {
            !onPi -> null
            onPhone -> R.string.home_delete_home_only
            else -> R.string.home_delete
        },
        download = when {
            phone is DownloadState.Downloading -> null
            onPhone -> R.string.item_copy_download_again
            else -> R.string.download
        },
        cancel = R.string.downloads_cancel.takeIf { phone is DownloadState.Downloading || home?.busy == true },
    )
}

@Composable
internal fun ItemCopyActions(id: MediaItemId, item: MediaItem?, download: DownloadState, home: HomeJob?) {
    val actions = LocalItemActions.current ?: return
    val homeDownloads = LocalHomeDownloads.current
    val offers = copyOffers(download, home.takeIf { homeDownloads != null })
    val onPhone = download is DownloadState.Downloaded
    val onPi = offers.removeFromPi != null
    Column(Modifier.testTag(COPY_ACTIONS_TAG)) {
        offers.download?.let { label ->
            item?.let {
                CopyActionButton(label, COPY_DOWNLOAD_TAG) {
                    Diag.log("download", "dewidebug ${id.value} item page: asks to download (hasPhoneCopy=$onPhone)")
                    actions.chooseDownload(it, it.pillar, askAnyway = true)
                }
            }
        }
        offers.cancel?.let { label ->
            CopyActionButton(label, COPY_CANCEL_TAG) {
                Diag.log(
                    "download",
                    "dewidebug ${id.value} item page: cancel the running download " +
                        "(phone=${download::class.simpleName} pi=${home?.state})",
                )
                actions.cancelDownload(id, "the item page")
            }
        }
        offers.removeFromPhone?.let { label ->
            CopyActionButton(label, COPY_REMOVE_PHONE_TAG) {
                Diag.log("download", "dewidebug ${id.value} item page: remove the phone copy (piCopyKept=$onPi)")
                if (onPi) homeDownloads?.deleteOnPhoneOnly(id) else actions.deleteDownload(id)
            }
        }
        offers.removeFromPi?.let { label ->
            CopyActionButton(label, COPY_REMOVE_PI_TAG) {
                Diag.log("download", "dewidebug ${id.value} item page: remove the Pi copy (phoneCopyKept=$onPhone)")
                homeDownloads?.cancel(id)
            }
        }
    }
}

@Composable
private fun CopyActionButton(@StringRes label: Int, tag: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
    }
}

const val PHONE_COPY_TAG = "copy-phone"
const val PI_COPY_TAG = "copy-pi"
const val COPY_ACTIONS_TAG = "copy-actions"
const val COPY_DOWNLOAD_TAG = "copy-download"
const val COPY_CANCEL_TAG = "copy-cancel"
const val COPY_REMOVE_PHONE_TAG = "copy-remove-phone"
const val COPY_REMOVE_PI_TAG = "copy-remove-pi"
