package com.dewijones92.totum.ui.library

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.RetryPlan
import com.dewijones92.totum.data.download.bytesWithItsKeptParts
import com.dewijones92.totum.data.download.clearFailed
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.torrent.extraIds
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.CleanupCandidate
import com.dewijones92.totum.domain.CleanupGroup
import com.dewijones92.totum.domain.CleanupSuggestion
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.StorageUsage
import com.dewijones92.totum.domain.asCleanupCandidate
import com.dewijones92.totum.domain.cause
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.domain.suggestCleanup
import com.dewijones92.totum.downloads.home.HomePlay
import com.dewijones92.totum.downloads.home.homePlayOf
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.showing
import com.dewijones92.totum.queue.PlacementChooser
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.RunFromRow
import com.dewijones92.totum.queue.edit
import com.dewijones92.totum.queue.playFromHere
import com.dewijones92.totum.ui.common.TrackedViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant

/**
 * Shows everything available offline — downloaded items across both pillars.
 *
 * The download records are the whole source. This used to combine podcast episodes with
 * download states, so a downloaded video sat on disk and never appeared here.
 */
@Suppress("TooManyFunctions") // One method per user action on the Library and Downloads pages.
class LibraryViewModel(
    private val queue: PlaybackQueue,
    private val downloads: DownloadManager,
    private val fileSize: (String) -> Long = { File(it).bytesWithItsKeptParts() },
    private val freeSpace: () -> Long? = { null },
    private val playStates: Flow<Map<MediaItemId, PlayState>> = flowOf(emptyMap()),
    private val locked: Flow<Set<MediaItemId>> = flowOf(emptySet()),
    private val now: () -> Instant = Instant::now,
    /** Injected so a test can drive the sizing pass; it is real disk IO in the app. */
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val operations: Operations? = null,
    private val deleting: (Int) -> String = { "$it" },
    private val homePlay: (PlayableItem) -> HomePlay? = { null },
    private val placementChooser: PlacementChooser? = null,
    private val pictureBytes: Flow<Long> = flowOf(0L),
) : TrackedViewModel("library") {

    /** A download with the space it actually occupies on disk. */
    data class Entry(val media: DownloadedMedia, val sizeBytes: Long) {
        val item get() = media.item
    }

    private val sort = MutableStateFlow(DownloadSort.DEFAULT)
    val sortOrder: StateFlow<DownloadSort> = sort.asStateFlow()

    fun setSort(order: DownloadSort) {
        sort.value = order
    }

    /**
     * What is being fetched RIGHT NOW, newest progress first.
     *
     * The Library listed only finished downloads, so the moment anything was actually happening
     * there was nowhere in the app that said so — Dewi, 2026-08-02: *"its not clear from gui what
     * is downloading atm"*. The queue's own rows now show progress too, but a download started
     * from anywhere else had no home at all, and "is it doing something?" is the question this
     * screen exists to answer.
     */
    /**
     * Every download row, whatever state it is in — the one stream the three sections come from.
     *
     * Shared rather than three separate queries so the sections cannot disagree, and because it is
     * the only stream that carries the ITEM for a row that has not finished. Without it an
     * in-progress row had no title to show and printed the raw media id instead.
     */
    private val records = downloads.observeRecords()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    val inProgress: StateFlow<List<InProgress>> = records
        .map { rows ->
            rows.mapNotNull { row ->
                (row.state as? DownloadState.Downloading)?.let { InProgress(row.item.item, it) }
            }.sortedByDescending { it.state.fraction ?: 0f }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    /** One download in flight: which item, and how far it has got. */
    data class InProgress(val item: MediaItem, val state: DownloadState.Downloading) {
        val id: MediaItemId get() = item.id
    }

    /**
     * A download that stopped without finishing, and why.
     *
     * These had nowhere to be shown at all: the Library listed finished downloads and in-flight
     * ones, so a failure simply vanished from the UI while its row sat in the database. Someone
     * waiting for an episode on a plane would find no episode and no explanation.
     */
    data class Failed(
        val item: MediaItem,
        val reason: String,
        val retry: RetryPlan? = null,
        val cause: DownloadFailureCause = DownloadFailureCause.OTHER,
        val playable: PlayableItem? = null,
    ) {
        val id: MediaItemId get() = item.id

        /** The app stopped at a file far too big to be only sound; a tap on this one row is the yes to it. */
        val fetchesAnyway: Boolean get() = cause == DownloadFailureCause.TOO_BIG_FOR_SOUND

        val canGoHome: Boolean get() = playable != null && retry == null && cause != DownloadFailureCause.PERMANENT
    }

    val failed: StateFlow<List<Failed>> = combine(records, downloads.retryPlans()) { rows, plans ->
        rows.mapNotNull { row ->
            (row.state as? DownloadState.Failed)?.let {
                Failed(row.item.item, it.reason, plans[row.item.item.id], it.cause, row.item)
            }
        }.sortedBy { it.item.title.lowercase() }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    val downloaded: StateFlow<List<Entry>> = combine(
        downloads.observeDownloaded(),
        sort,
    ) { items, order ->
        // Sized off the main thread: this stats a file per download, which is cheap but
        // is still disk IO and there is no reason for it to be on the frame path.
        withContext(io) {
            // Sized FIRST, then ordered: a sort by size cannot work on a list that does not know
            // its sizes yet, and doing it the other way round silently produced source order.
            val sized = items.map { Entry(it, fileSize(it.localPath)) }
            DownloadSort.effective(order, items.addedKnown { it.downloadedAt }).sortedBy(
                sized,
                item = { it.item },
                size = { it.sizeBytes },
                added = { it.media.downloadedAt?.toEpochMilli() }
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    /**
     * What the downloads are costing. Derived from the same list rather than counted
     * separately, so the header can never disagree with the rows under it. The pictures saved
     * with the downloads are added on top.
     */
    val storage: StateFlow<StorageUsage> = combine(downloaded, pictureBytes) { entries, pictures ->
        StorageUsage(entries.size, entries.sumOf { it.sizeBytes } + pictures, freeSpace())
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), StorageUsage.Empty)

    val cleanup: StateFlow<List<CleanupSuggestion>> = combine(
        downloaded,
        playStates,
        queue.state.map { snapshot -> snapshot.entries.map { it.item.item.id }.toSet() }.distinctUntilChanged(),
        locked,
    ) { entries, states, queued, held ->
        val candidates = entries.filterNot { it.item.id in held }.map { entry ->
            entry.media.asCleanupCandidate(
                sizeBytes = entry.sizeBytes,
                finished = states[entry.item.id] == PlayState.Played,
                queued = entry.item.id in queued,
            )
        }
        suggestCleanup(candidates, now()).also { groups ->
            val loaded = lastCleanupLine != null || entries.isNotEmpty()
            cleanupLine(candidates, groups, held.size).takeIf { loaded && it != lastCleanupLine }?.let {
                lastCleanupLine = it
                Diag.log("library", it)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    private var lastCleanupLine: String? = null

    fun deleteSuggested(group: CleanupGroup, ids: List<MediaItemId>) {
        if (ids.isEmpty()) return
        val byId = downloaded.value.associateBy { it.item.id }
        val bytes = ids.sumOf { byId[it]?.sizeBytes ?: 0L }
        val wanted = ids.toSet()
        val dequeued = queue.state.value.entries.count { it.item.item.id in wanted }
        if (dequeued > 0) queue.edit(QueueEdit.Remove(wanted.map { it.value }))
        Diag.log(
            "library",
            "clean-up $group: deleting ${ids.size} file(s), ${formatBytes(bytes)}, $dequeued taken out of the queue: " +
                ids.joinToString { id ->
                    val entry = byId[id]
                    "${id.value} (${entry?.sizeBytes?.let(::formatBytes) ?: "size unknown"}, " +
                        "downloaded=${entry?.media?.downloadedAt ?: "unknown"} " +
                        "opened=${entry?.media?.openedAt ?: "never"})"
                },
        )
        viewModelScope.deleteShown(operations, "clean-up:$group", deleting(ids.size), ids, downloads)
    }

    /** Songs on the phone gathered by album, for playing or removing a whole album at once. */
    val albums: StateFlow<List<AlbumOnPhone>> = downloads.observeDownloaded()
        .map(::albumsOnThisPhone)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    fun playAlbum(album: AlbumOnPhone, placement: PlayPlacement = PlayPlacement.NOW) {
        Diag.log(
            "library",
            "play album on the phone \"${album.album.title}\": ${album.songs.size} songs from their files " +
                "(${placement.diagName})"
        )
        queue.placeAll(
            placement,
            album.songs.map { it.offline },
            QueueGroup("album:${album.key}", album.album.title),
        )
    }

    fun deleteAlbum(album: AlbumOnPhone) {
        Diag.log("library", "remove album from the phone \"${album.album.title}\": ${album.songs.size} files")
        viewModelScope.deleteShown(
            operations,
            "album:${album.key}",
            deleting(album.songs.size),
            album.songs.map { it.item.id },
            downloads
        )
    }

    /** Plays the local file, through the queue like every other tap. */
    fun play(entry: Entry) {
        viewModelScope.launch { queue.playNow(entry.media.offline) }
    }

    fun playFromHome(item: PlayableItem) {
        val group = homePlay(item)
        if (group == null) {
            Diag.log("library", "${item.item.id.value}: played from its row at home on its own, not in a torrent group")
            viewModelScope.launch { queue.playNow(item) }
            return
        }
        Diag.log(
            "library",
            "${item.item.id.value}: played from home through its torrent's group \"${group.group.title}\" " +
                "(${group.items.size} file(s) at home)",
        )
        queue.playFromHere(
            placementChooser,
            "downloads row at home",
            group.group.title,
            RunFromRow(group.items, group.startAt, group.group),
        )
    }

    fun delete(entry: Entry) {
        viewModelScope.launch { downloads.deleteSoon(entry.item.id) }
    }

    /** Starts a failed download over, fetching the variant originally asked for. */
    fun retry(id: MediaItemId) {
        viewModelScope.launch { downloads.retry(id) }
    }

    fun retryMany(ids: Collection<MediaItemId>) {
        viewModelScope.launch { downloads.retryMany(ids) }
    }

    /** Forgets a failed download without retrying it. */
    fun dismiss(id: MediaItemId) {
        viewModelScope.launch { downloads.delete(id) }
    }

    fun retryAll() {
        val (tooBig, others) = failed.value.filter { it.retry == null }.partition { it.fetchesAnyway }
        Diag.log(
            "download",
            "retry all: ${others.size} failed download(s) started again, and ${tooBig.size} too big to be only sound " +
                "looked for again without fetching a film",
        )
        viewModelScope.launch {
            others.forEach { downloads.retry(it.id) }
            downloads.retryMany(tooBig.map { it.id })
        }
    }

    fun clearFailed() {
        viewModelScope.launch { downloads.clearFailed("Clear all in Downloads") }
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val resources = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]?.resources
                LibraryViewModel(
                    queue = container.playbackQueue,
                    downloads = container.downloadManager,
                    freeSpace = container::freeDownloadSpaceBytes,
                    playStates = container.playbackProgressStore.observeStates(),
                    locked = container.lockingDownloads.locks.locked,
                    operations = container.operations,
                    deleting = { n -> resources?.getQuantityString(R.plurals.deleting_downloads, n, n) ?: "$n" },
                    homePlay = { item ->
                        homePlayOf(
                            item,
                            container.homeDownloads.jobs.value.values,
                            container.torrentsSeen?.records?.value.orEmpty().extraIds(),
                        )
                    },
                    placementChooser = container.placementChooser,
                    pictureBytes = container.pictures?.saved?.usage?.map { it.bytes } ?: flowOf(0L),
                )
            }
        }
    }
}

private fun cleanupLine(candidates: List<CleanupCandidate>, groups: List<CleanupSuggestion>, locked: Int): String {
    val line = groups.joinToString { "${it.group}=${it.count}/${formatBytes(it.bytes)}" }.ifEmpty { "none" }
    val undated = candidates.count { it.lastTouched == null }
    return "clean-up suggestions from ${candidates.size} download(s): $line " +
        "(no download or open date on $undated, so never called unopened; $locked locked, left out)"
}

private fun CoroutineScope.deleteShown(
    operations: Operations?,
    key: String,
    label: String,
    ids: List<MediaItemId>,
    downloads: DownloadManager,
) {
    if (operations?.isRunning(key) == true) return Diag.log("library", "$key: already deleting; tap ignored")
    launch { operations.showing(key, label) { ids.forEach { downloads.delete(it) } } }
}
