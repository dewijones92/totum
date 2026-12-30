package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.domain.CopyCaptions
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps the caption files of each download once it has landed, and writes down in the [book] what came of them. Those
 * that did not come are tried again when a new copy lands, and when the copy is opened with a connection.
 */
internal class CaptionsOfDownloads(
    private val keeper: CaptionKeeper,
    private val store: DownloadStore,
    private val book: DownloadFactsBook,
    private val connectivity: Connectivity,
    private val scope: CoroutineScope,
) {
    private val atWork = ConcurrentHashMap.newKeySet<MediaItemId>()

    fun forget(id: MediaItemId) = keeper.forget(id)

    /** They are written down as owed first, so that an app that goes away half-way knows of them when it is back. */
    fun keepSoon(item: PlayableItem, audioOnly: Boolean, mayLookUp: Boolean = !audioOnly) {
        val id = item.item.id
        atWork += id
        book.captions(id) { before -> if (before == CopyCaptions.MISSING) before else CopyCaptions.OWED }
        scope.launch { keep(item, audioOnly, mayLookUp) }.invokeOnCompletion { atWork -= id }
    }

    private suspend fun keep(item: PlayableItem, audioOnly: Boolean, mayLookUp: Boolean) {
        val id = item.item.id
        val came = runCatching { keeper.keep(item, audioOnly, mayLookUp) }.getOrElse {
            if (it is CancellationException) throw it
            Diag.warn(TAG, "dewidebug ${id.value} keeping its captions failed; the download stands", it)
            Vitals.add("captions.keepThrew")
            CaptionsKept.NOT_FETCHED
        }
        if (store.get(id) !is DownloadState.Downloaded) {
            Diag.log(TAG, "dewidebug ${id.value} was deleted while its captions were being kept; removing them")
            return keeper.forget(id)
        }
        book.captions(id) { before ->
            when (came) {
                CaptionsKept.KEPT, CaptionsKept.NONE_OFFERED -> CopyCaptions.SETTLED
                CaptionsKept.NOT_FETCHED -> CopyCaptions.MISSING
                CaptionsKept.AS_BEFORE -> if (before == CopyCaptions.OWED) CopyCaptions.SETTLED else before
            }
        }
    }

    /**
     * A sound-only copy asks for no lookup only for its captions, unless it said that they are missing: then the person
     * who plays it was promised another try.
     */
    suspend fun opened(id: MediaItemId) {
        val captions = book.byItem.value[id]?.ofTheCopy()?.captions ?: CopyCaptions.SETTLED
        if (captions == CopyCaptions.SETTLED) return
        val online = connectivity.now().online
        val copy = store.get(id) as? DownloadState.Downloaded
        val item = store.request(id)?.item.takeIf { online }
        if (copy == null || item == null || id in atWork) {
            return Diag.log(TAG, "dewidebug ${id.value} opened, its captions $captions; not tried now [online=$online]")
        }
        Diag.log(TAG, "dewidebug ${id.value} opened, its captions $captions: trying again")
        keepSoon(item, copy.audioOnly, mayLookUp = captions == CopyCaptions.MISSING || !copy.audioOnly)
    }

    private companion object {
        const val TAG = "captions"
    }
}
