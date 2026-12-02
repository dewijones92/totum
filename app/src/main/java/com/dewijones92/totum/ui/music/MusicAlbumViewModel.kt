package com.dewijones92.totum.ui.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.OfflineCount
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.offlineCount
import com.dewijones92.totum.innertube.music.MusicAlbum
import com.dewijones92.totum.innertube.music.MusicResult
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.music.DiscoverSeed
import com.dewijones92.totum.music.MusicRadio
import com.dewijones92.totum.music.MusicSources
import com.dewijones92.totum.music.toMediaItem
import com.dewijones92.totum.music.toPlayable
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.pins.RecentActions
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.RandomStarts
import com.dewijones92.totum.stats.StatsLog
import com.dewijones92.totum.stats.UseKind
import com.dewijones92.totum.ui.common.MusicPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MusicAlbumViewModel(
    private val page: MusicPage.Album,
    private val catalogue: YouTubeMusicCatalogue,
    private val queue: PlaybackQueue,
    private val downloads: DownloadManager,
    private val radio: MusicRadio,
    private val appScope: CoroutineScope,
    private val recent: RecentActions? = null,
    private val stats: StatsLog? = null,
    private val randomStarts: RandomStarts? = null,
    private val operations: Operations? = null,
) : ViewModel() {

    sealed interface State {
        data object Loading : State
        data class Loaded(val album: MusicAlbum, val tracks: List<MediaItem>) : State
        data class Failed(val detail: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    val offline: StateFlow<OfflineCount> = combine(_state, downloads.observeDownloads()) { state, downloaded ->
        offlineCount((state as? State.Loaded)?.tracks.orEmpty().map { it.id }, downloaded)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), OfflineCount(0, 0, 0))

    init {
        load()
    }

    fun load() {
        _state.value = State.Loading
        viewModelScope.launch {
            operations.tracking("page:${page.label}", OperationKind.OPEN_PAGE, page.title) {
                val result = (page.browseId ?: findByTitle())?.let { catalogue.album(it) }
                    ?: page.playlistId?.let { catalogue.albumForPlaylist(it) }
                    ?: MusicResult.Failure("no album called \"${page.title}\"")
                _state.value = when (result) {
                    is MusicResult.Success -> {
                        val album = result.value
                        Diag.log(
                            "music",
                            "album ${album.browseId} \"${album.title}\" loaded: ${album.tracks.size} tracks",
                        )
                        val tracks = album.tracks.map { it.toMediaItem(MusicSources.album(album.browseId)) }
                        tracks.forEach { downloads.learnFacts(it) }
                        State.Loaded(album, tracks)
                    }
                    is MusicResult.Failure -> {
                        Diag.warn("music", "album ${page.label} failed: ${result.detail}")
                        State.Failed(result.detail)
                    }
                }
                when (val now = _state.value) {
                    is State.Failed -> OperationEnd.Failed(now.detail)
                    else -> OperationEnd.Done(1)
                }
            }
        }
    }

    private suspend fun findByTitle(): String? {
        if (page.playlistId != null) return null
        val query = listOfNotNull(page.title, page.artist).joinToString(" ")
        val found = (catalogue.albums(query, limit = SEARCH_LIMIT) as? MusicResult.Success)?.value?.items.orEmpty()
        val exact = found.firstOrNull { it.title.equals(page.title, ignoreCase = true) }
        Diag.log(
            "music",
            "album \"${page.title}\" has no id; search \"$query\" found ${found.size}, " +
                "exact=${exact?.browseId ?: "none"}",
        )
        return exact?.browseId
    }

    fun play(fromIndex: Int = 0, placement: PlayPlacement = PlayPlacement.NOW) {
        val loaded = _state.value as? State.Loaded ?: return
        val run = loaded.playables().drop(fromIndex)
        Diag.log(
            "music",
            "play album \"${loaded.album.title}\" from track ${fromIndex + 1}: ${run.size} (${placement.diagName})"
        )
        queue.placeAll(placement, run, loaded.group())
        loaded.remember(shuffled = false)
    }

    fun shuffle(startAtRandom: Boolean? = null, placement: PlayPlacement = PlayPlacement.NOW) {
        val loaded = _state.value as? State.Loaded ?: return
        Diag.log("music", "shuffle album \"${loaded.album.title}\": ${loaded.tracks.size} (${placement.diagName})")
        val shuffled = loaded.playables().shuffled()
        randomStarts?.assign(shuffled.map { it.item }, "album \"${loaded.album.title}\"", startAtRandom)
        queue.placeAll(placement, shuffled, loaded.group(), reason = PlayReason.Chosen(ChosenWay.SHUFFLE))
        stats?.use(UseKind.SHUFFLE, "album")
        loaded.remember(shuffled = true)
    }

    private fun State.Loaded.remember(shuffled: Boolean) {
        recent?.record(
            Pin.Album(album.browseId, album.title, album.thumbnailUrl?.value, shuffled),
            from = if (shuffled) "album shuffled" else "album played",
        )
    }

    fun addToEnd() {
        val loaded = _state.value as? State.Loaded ?: return
        Diag.log("music", "album \"${loaded.album.title}\" added to the end: ${loaded.tracks.size}")
        queue.enqueueAll(loaded.playables(), loaded.group())
    }

    fun download(): Int {
        val loaded = _state.value as? State.Loaded ?: return 0
        Diag.log("music", "download album \"${loaded.album.title}\": ${loaded.tracks.size} as audio")
        appScope.launch { loaded.playables().forEach { downloads.download(it, audioOnly = true) } }
        return loaded.tracks.size
    }

    fun startRadio() {
        val loaded = _state.value as? State.Loaded ?: return
        val seed = loaded.album.radio ?: return Diag.warn("music", "album \"${loaded.album.title}\" has no radio seed")
        appScope.launch { radio.start(seed, loaded.album.title) }
    }

    fun startDiscover() {
        val loaded = _state.value as? State.Loaded ?: return
        val album = loaded.album
        val seed = DiscoverSeed(
            title = album.title,
            artistId = album.artistBrowseId,
            artistName = album.artist,
            albumId = album.browseId,
        )
        appScope.launch { radio.startDiscover(seed) }
    }

    private fun State.Loaded.playables(): List<PlayableItem> =
        album.tracks.map { it.toPlayable(MusicSources.album(album.browseId)) }

    private fun State.Loaded.group(): QueueGroup = QueueGroup(id = "album:${album.browseId}", title = album.title)

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L
        private const val SEARCH_LIMIT = 5

        fun factory(container: AppContainer, page: MusicPage.Album): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MusicAlbumViewModel(
                    page,
                    container.musicCatalogue,
                    container.playbackQueue,
                    container.downloadManager,
                    container.musicRadio,
                    container.applicationScope,
                    container.recentActions,
                    container.statsLog,
                    container.randomStarts,
                    container.operations,
                )
            }
        }
    }
}
