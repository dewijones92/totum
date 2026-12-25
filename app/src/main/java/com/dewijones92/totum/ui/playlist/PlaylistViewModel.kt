package com.dewijones92.totum.ui.playlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.CollectionMember
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.OfflineCount
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.asMember
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.domain.offlineCountOf
import com.dewijones92.totum.downloads.CollectionDownloads
import com.dewijones92.totum.innertube.feeds.FeedVideo
import com.dewijones92.totum.innertube.playlists.YouTubePlaylists
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.stars.accountPlaylistSource
import com.dewijones92.totum.ui.common.InOrder
import com.dewijones92.totum.ui.common.MediaSort
import com.dewijones92.totum.ui.common.SortedOnce
import com.dewijones92.totum.ui.common.toMediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Backs a playlist page: its videos, read live from the account. Videos play and
 * download through the same shared seams every other list uses.
 */
class PlaylistViewModel(
    private val browseId: String,
    title: String,
    private val playlists: YouTubePlaylists,
    private val queue: PlaybackQueue,
    private val downloads: DownloadManager,
    private val contentKind: MediaContentKind? = null,
) : ViewModel() {

    private val sourceId = accountPlaylistSource(browseId)

    data class UiState(
        val title: String,
        val videos: List<MediaItem> = emptyList(),
        val loading: Boolean = true,
        val error: Boolean = false,
        val downloadStates: Map<MediaItemId, DownloadState> = emptyMap(),
        val refreshing: Boolean = false,
        val sort: MediaSort = MediaSort.DEFAULT,
        val canLoadMore: Boolean = false,
        /** A further page is in flight — drives the footer spinner and blocks re-asking. */
        val loadingMore: Boolean = false,
        val nextPageFailed: Boolean = false,
        val offline: OfflineCount = OfflineCount.NONE,
    ) {
        val nameSettled: Boolean get() = title.isNotBlank() || (!loading && !error)
    }

    private val pages = PlaylistPages(playlists, browseId, viewModelScope) { it.listed() }
    private val refreshing = MutableStateFlow(false)
    private val sort = MutableStateFlow(MediaSort.DEFAULT)

    private val sorted = SortedOnce("playlist")

    /** A page with its videos in order, made without the downloads so that their progress does not make it again. */
    private class Listed(val page: PlaylistPages.State, val videos: InOrder, val members: List<CollectionMember>)

    private val listed = combine(pages.state, sort) { page, order ->
        Listed(page, sorted.of(page.videos, order), page.videos.map { it.asPlayable().asMember })
    }

    val uiState: StateFlow<UiState> = combine(
        listed,
        downloads.observeDownloads(),
        refreshing,
    ) { view, downloadStates, refreshing ->
        val f = view.page
        UiState(
            title = title.ifBlank { f.title.orEmpty() },
            videos = view.videos.items,
            loading = f.loading,
            error = f.error,
            downloadStates = downloadStates,
            refreshing = refreshing,
            sort = view.videos.order,
            canLoadMore = f.next != null,
            loadingMore = f.loadingMore,
            nextPageFailed = f.nextPageFailed,
            offline = offlineCountOf(view.members, downloadStates),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState(title))

    init {
        load()
    }

    fun load(): Unit = pages.load()

    fun refresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            pages.refreshed()
            refreshing.value = false
        }
    }

    fun loadMore(): Unit = pages.loadMore()

    suspend fun everything(onFound: (Int) -> Unit): CollectionDownloads.Found {
        val walk = pages.everything(onFound)
        return CollectionDownloads.Found(walk.items.map { it.asPlayable() }, whole = walk.whole)
    }

    private fun FeedVideo.listed(): MediaItem =
        toMediaItem(sourceId).let { item -> contentKind?.let { item.copy(contentKind = it) } ?: item }

    fun setSort(order: MediaSort) {
        sort.value = order
    }

    fun play(video: MediaItem) {
        val watchUrl = video.mediaUrl ?: return
        viewModelScope.launch { queue.playNow(PlayableItem(video, PlayHandle.Video(watchUrl))) }
    }

    fun deleteDownload(video: MediaItem) {
        viewModelScope.launch { downloads.deleteSoon(video.id) }
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        fun factory(
            container: AppContainer,
            browseId: String,
            title: String,
            contentKind: MediaContentKind? = null,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    PlaylistViewModel(
                        browseId = browseId,
                        title = title,
                        playlists = container.youTubePlaylists,
                        queue = container.playbackQueue,
                        downloads = container.downloadManager,
                        contentKind = contentKind,
                    )
                }
            }
    }
}
