package com.dewijones92.totum.downloads

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.DownloadOrigin
import com.dewijones92.totum.data.download.withDownloadOrigin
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class EpisodeDownloads(
    private val downloads: DownloadManager,
    private val scope: CoroutineScope,
    private val operations: Operations? = null,
    private val home: HomeDownloads? = null,
    private val pausedNote: (Int) -> String? = { null },
    private val cancel: DownloadCancel = DownloadCancel(downloads, home, scope),
) {
    val homeAvailable: Boolean get() = home?.available == true

    data class Ask(
        val title: String,
        val items: List<PlayableItem>,
        val details: Map<MediaItemId, TorrentFileDetail> = emptyMap(),
        val poster: Deferred<HttpUrl?>? = null,
        val whole: WholeList? = null,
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
        whole: WholeList? = null,
    ) {
        val ask = Ask(title, items, details, poster, whole)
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
                items.forEach { atHome.start(it, it.fetchedAs(choice)) }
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
                val held = downloads.observeDownloads().first()
                val upgrading = picked.filter { replacesSound(it, held[it.item.id], choice) }
                    .mapTo(HashSet()) { it.item.id }
                coroutineScope {
                    val failedUpgrades = MutableStateFlow(emptySet<MediaItemId>())
                    val watching = launch(start = CoroutineStart.UNDISPATCHED) {
                        downloads.events().filter { it.item.id in upgrading && it.state is DownloadState.Failed }
                            .collect { failedUpgrades.update { now -> now + it.item.id } }
                    }
                    try {
                        enqueue(picked, choice, wifiOnly)
                        followToTheEnd(picked.map { it.item.id }.toSet(), upgrading, failedUpgrades, progress)
                    } finally {
                        watching.cancel()
                    }
                }
            }
        }
    }

    private suspend fun followToTheEnd(
        ids: Set<MediaItemId>,
        upgrading: Set<MediaItemId>,
        failedUpgrades: Flow<Set<MediaItemId>>,
        progress: Operations.Progress?,
    ): OperationEnd {
        try {
            val started = mutableSetOf<MediaItemId>()
            val keptSound = { id: MediaItemId, state: DownloadState? ->
                id in upgrading && state is DownloadState.Downloaded && state.audioOnly
            }
            val landed = { id: MediaItemId, state: DownloadState? ->
                state is DownloadState.Downloaded && !keptSound(id, state)
            }
            val settled = combine(
                downloads.observeDownloads().map { states -> ids.associateWith { states[it] } },
                failedUpgrades,
            ) { now, failedNow -> now to failedNow }
                .onEach { (now, _) ->
                    started += now.filterValues { it is DownloadState.Downloading }.keys
                    progress?.report(step = now.count { (id, state) -> landed(id, state) })
                    val paused = now.values.count { it is DownloadState.Downloading && it.phase.isPaused }
                    progress?.detail(pausedNote(paused).takeIf { paused > 0 })
                }
                .first { (now, failedNow) ->
                    now.all { (id, state) ->
                        when {
                            keptSound(id, state) -> id in failedNow || id in started
                            else -> state.isSettled() || (id in started && state.isGone())
                        }
                    }
                }.first
            val done = settled.count { (id, state) -> landed(id, state) }
            val failed = settled.count { (id, state) -> state is DownloadState.Failed || keptSound(id, state) }
            Diag.log(
                TAG,
                "dewidebug episode batch settled: $done downloaded, $failed failed, of ${ids.size} " +
                    "[upgrades=${upgrading.size}, soundCopiesKept=${settled.count { (id, s) -> keptSound(id, s) }}]",
            )
            return if (done == 0) OperationEnd.Nothing else OperationEnd.Done(done, partial = failed > 0)
        } catch (cancelled: CancellationException) {
            Diag.log(TAG, "episode batch cancelled from the strip: stopping what is still running of ${ids.size}")
            cancel.cancel(ids, "the strip's cancel of an episode batch")
            throw cancelled
        }
    }

    private fun DownloadState?.isSettled() = this is DownloadState.Downloaded || this is DownloadState.Failed

    private fun DownloadState?.isGone() = this == null || this is DownloadState.NotDownloaded

    private suspend fun enqueue(picked: List<PlayableItem>, choice: DownloadChoice, wifiOnly: Boolean) {
        picked.forEach { item ->
            val asSound = item.handle is PlayHandle.Video && (item.isSong || choice == DownloadChoice.Sound)
            val picture = item.handle is PlayHandle.Video && !asSound
            val height = (choice as? DownloadChoice.Video)?.maxHeight?.takeIf { picture }
            val origin = if (wifiOnly) DownloadOrigin.WIFI_ONLY else DownloadOrigin.HAND
            withDownloadOrigin(origin) { downloads.download(item, audioOnly = asSound, maxHeight = height) }
        }
    }

    companion object {
        private const val TAG = "download"

        fun batchKey(title: String): String = "episodes:$title"
    }
}

internal val PlayableItem.isSong: Boolean get() = item.contentKind == MediaContentKind.MUSIC

private fun PlayableItem.fetchedAs(choice: DownloadChoice): DownloadChoice? = when {
    handle !is PlayHandle.Video -> null
    isSong -> DownloadChoice.Sound
    else -> choice
}

private fun replacesSound(item: PlayableItem, state: DownloadState?, choice: DownloadChoice): Boolean =
    state is DownloadState.Downloaded && state.audioOnly && choice is DownloadChoice.Video &&
        item.handle is PlayHandle.Video && !item.isSong

internal fun startsTicked(
    item: PlayableItem,
    state: DownloadState?,
    choice: DownloadChoice,
    extra: Boolean = false,
): Boolean = !extra && (state !is DownloadState.Downloaded || replacesSound(item, state, choice))
