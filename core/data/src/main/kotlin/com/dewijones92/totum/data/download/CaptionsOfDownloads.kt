package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps the caption files of each download once it has landed, and writes down in the [book] when they could not be
 * fetched. They are tried again when a new copy lands, and when the copy is opened with a connection.
 */
internal class CaptionsOfDownloads(
    private val keeper: CaptionKeeper,
    private val store: DownloadStore,
    private val book: DownloadFactsBook,
    private val connectivity: Connectivity,
    private val scope: CoroutineScope,
) {
    private val tryingAgain = ConcurrentHashMap.newKeySet<MediaItemId>()

    fun forget(id: MediaItemId) = keeper.forget(id)

    fun keepSoon(item: PlayableItem, audioOnly: Boolean): Job = scope.launch {
        val id = item.item.id
        val came = runCatching { keeper.keep(item, audioOnly) }.getOrElse {
            if (it is CancellationException) throw it
            Diag.warn(TAG, "dewidebug ${id.value} keeping its captions failed; the download stands", it)
            Vitals.add("captions.keepThrew")
            CaptionsKept.NOT_FETCHED
        }
        if (store.get(id) !is DownloadState.Downloaded) {
            Diag.log(TAG, "dewidebug ${id.value} was deleted while its captions were being kept; removing them")
            keeper.forget(id)
        } else if (came != CaptionsKept.NOT_ASKED) {
            book.captions(id, missing = came == CaptionsKept.NOT_FETCHED)
        }
    }

    suspend fun opened(id: MediaItemId) {
        if (book.byItem.value[id]?.ofTheCopy()?.captionsMissing != true) return
        val online = connectivity.now().online
        val copy = store.get(id) as? DownloadState.Downloaded
        val item = store.request(id)?.item.takeIf { online }
        if (copy == null || item == null || !tryingAgain.add(id)) {
            return Diag.log(TAG, "dewidebug ${id.value} opened without its captions; not tried now [online=$online]")
        }
        Diag.log(TAG, "dewidebug ${id.value} opened, and its captions could not be fetched before: trying again")
        keepSoon(item, copy.audioOnly).invokeOnCompletion { tryingAgain -= id }
    }

    private companion object {
        const val TAG = "captions"
    }
}
