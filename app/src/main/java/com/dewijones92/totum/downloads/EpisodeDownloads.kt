package com.dewijones92.totum.downloads

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.torrent.TorrentFileDetail
import com.dewijones92.totum.data.torrent.TorrentFileRole
import com.dewijones92.totum.data.torrent.TorrentPlayables
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.isPaused
import com.dewijones92.totum.downloads.home.HomeDownloads
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.settings.DownloadPlace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class EpisodeDownloads(
    private val downloads: DownloadManager,
    private val scope: CoroutineScope,
    private val operations: Operations? = null,
    private val home: HomeDownloads? = null,
    private val pausedNote: (Int) -> String? = { null },
) {
    val homeAvailable: Boolean get() = home?.available == true

    data class Ask(
        val title: String,
        val items: List<PlayableItem>,
        val details: Map<MediaItemId, TorrentFileDetail> = emptyMap(),
        val poster: Deferred<HttpUrl?>? = null,
    ) {
        val offersAChoice: Boolean get() = items.any { it.handle is PlayHandle.Video && !it.isSong }
        val extras: Set<MediaItemId> get() = details.filterValues { it.role == TorrentFileRole.EXTRA }.keys
    }

    private val _asking = MutableStateFlow<Ask?>(null)
    val asking: StateFlow<Ask?> = _asking.asStateFlow()

    fun ask(
        title: String,
        items: List<PlayableItem>,
        details: Map<MediaItemId, TorrentFileDetail> = emptyMap(),
        poster: Deferred<HttpUrl?>? = null,
    ) {
        val ask = Ask(title, items, details, poster)
        Diag.log(
            TAG,
            "choose episodes of \"$title\": ${items.size} offered, ${items.size - ask.extras.size} ticked, " +
                "${ask.extras.size} extra(s) left unticked",
        )
        _asking.value = ask
    }

    fun dismiss() {
        _asking.value?.let { Diag.log(TAG, "choose episodes of \"${it.title}\": closed") }
        _asking.value = null
    }

    fun start(ask: Ask, chosen: Set<MediaItemId>, choice: DownloadChoice, place: DownloadPlace = DownloadPlace.PHONE) {
        val picked = ask.items.filter { it.item.id in chosen }
        val atHome = home?.takeIf { place == DownloadPlace.HOME && it.available }
        if (atHome != null) {
            Diag.log(TAG, "sending ${picked.size} of ${ask.items.size} from \"${ask.title}\" home as ${choice.stored}")
            _asking.value = null
            val send = { items: List<PlayableItem> ->
                items.forEach { atHome.start(it, choice.takeIf { _ -> it.handle is PlayHandle.Video }) }
            }
            val poster = ask.poster
            if (poster == null) {
                send(picked)
            } else {
                scope.launch { send(TorrentPlayables.withPoster(picked, poster.await())) }
            }
            return
        }
        Diag.log(
            TAG,
            "downloading ${picked.size} of ${ask.items.size} from \"${ask.title}\" as ${choice.stored} " +
                "(a few at a time; torrents and podcasts as their files)",
        )
        _asking.value = null
        fetchBatch(ask.title, picked, choice)
    }

    fun fetchBatch(title: String, picked: List<PlayableItem>, choice: DownloadChoice, wifiOnly: Boolean = false) {
        scope.launch {
            operations.tracking(batchKey(title), OperationKind.DOWNLOAD_BATCH, title) { progress ->
                progress?.report(step = 0, steps = picked.size)
                enqueue(picked, choice, wifiOnly)
                followToTheEnd(picked.map { it.item.id }.toSet(), progress)
            }
        }
    }

    private suspend fun followToTheEnd(ids: Set<MediaItemId>, progress: Operations.Progress?): OperationEnd {
        try {
            val started = mutableSetOf<MediaItemId>()
            val settled = downloads.observeDownloads().map { states -> ids.associateWith { states[it] } }
                .onEach { now ->
                    started += now.filterValues { it is DownloadState.Downloading }.keys
                    progress?.report(step = now.values.count { it is DownloadState.Downloaded })
                    val paused = now.values.count { it is DownloadState.Downloading && it.phase.isPaused }
                    progress?.detail(pausedNote(paused).takeIf { paused > 0 })
                }
                .first { now -> now.all { (id, state) -> state.isSettled() || (id in started && state.isGone()) } }
            val done = settled.values.count { it is DownloadState.Downloaded }
            val failed = settled.values.count { it is DownloadState.Failed }
            Diag.log(TAG, "episode batch settled: $done downloaded, $failed failed, of ${ids.size}")
            return if (done == 0) OperationEnd.Nothing else OperationEnd.Done(done, partial = failed > 0)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                val states = downloads.observeDownloads().first()
                val stopping = ids.filter { states[it] is DownloadState.Downloading }
                Diag.log(TAG, "episode batch cancelled from the strip: stopping ${stopping.size} still downloading")
                stopping.forEach { downloads.cancel(it) }
            }
            throw cancelled
        }
    }

    private fun DownloadState?.isSettled() = this is DownloadState.Downloaded || this is DownloadState.Failed

    private fun DownloadState?.isGone() = this == null || this is DownloadState.NotDownloaded

    private suspend fun enqueue(picked: List<PlayableItem>, choice: DownloadChoice, wifiOnly: Boolean) {
        picked.forEach { item ->
            if (wifiOnly) downloads.markWifiOnly(item.item.id)
            val asSound = item.handle is PlayHandle.Video && (item.isSong || choice == DownloadChoice.Sound)
            val picture = item.handle is PlayHandle.Video && !asSound
            val height = (choice as? DownloadChoice.Video)?.maxHeight?.takeIf { picture }
            downloads.download(item, audioOnly = asSound, maxHeight = height)
        }
    }

    companion object {
        private const val TAG = "download"

        fun batchKey(title: String): String = "episodes:$title"
    }
}

private val PlayableItem.isSong: Boolean get() = item.contentKind == MediaContentKind.MUSIC

internal fun startsTicked(
    item: PlayableItem,
    state: DownloadState?,
    choice: DownloadChoice,
    extra: Boolean = false,
): Boolean = !extra && (
    state !is DownloadState.Downloaded ||
        (state.audioOnly && choice is DownloadChoice.Video && item.handle is PlayHandle.Video && !item.isSong)
    )
