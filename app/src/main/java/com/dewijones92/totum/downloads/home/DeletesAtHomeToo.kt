package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.withFirmHeight
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

internal object KeepsHomeCopy : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<KeepsHomeCopy>
}

suspend fun DownloadManager.deleteOnThisPhoneOnly(id: MediaItemId) = withContext(KeepsHomeCopy) { delete(id) }

suspend fun DownloadManager.fetchSmallerCopy(item: PlayableItem, maxHeight: Int) {
    Diag.log(
        "download",
        "replacing the copy of ${item.item.id.value} this device cannot decode, up to ${maxHeight}p; " +
            "it stays until the new one lands, and a copy at home is kept",
    )
    withFirmHeight { replace(item, audioOnly = false, maxHeight = maxHeight) }
}

class DeletesAtHomeToo(
    private val inner: DownloadManager,
    private val home: () -> HomeDownloads,
) : DownloadManager by inner {

    override suspend fun deleteSoon(id: MediaItemId): Unit = delete(id)

    override suspend fun delete(id: MediaItemId) {
        val nothingLandedHere = inner.observe(id).first() is DownloadState.Failed
        inner.delete(id)
        val kept = inner.observe(id).first() is DownloadState.Downloaded
        if (kept) {
            Diag.log("home", "${id.value} kept on the phone (locked?); its copy at home is kept too")
            return
        }
        if (coroutineContext[KeepsHomeCopy.Key] != null) {
            Diag.log("home", "${id.value} deleted on the phone only, as asked; its copy at home is kept")
            return
        }
        if (nothingLandedHere) {
            if (home().heardOf(id) != null) {
                Diag.log("home", "dewidebug ${id.value}: a failed phone copy was cleared; its copy at home is kept")
            }
            return
        }
        if (home().heardOf(id) != null) {
            Diag.log("home", "${id.value} deleted on the phone; deleting its copy at home too")
            home().cancel(id)
        }
    }
}
