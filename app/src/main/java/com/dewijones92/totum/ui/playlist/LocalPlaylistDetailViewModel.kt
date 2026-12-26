package com.dewijones92.totum.ui.playlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.playlist.LocalPlaylistStore
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.LocalPlaylist
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.OfflineCount
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.domain.asMember
import com.dewijones92.totum.domain.offlineCountOf
import com.dewijones92.totum.downloads.CollectionDownloads
import com.dewijones92.totum.downloads.observeStandings
import com.dewijones92.totum.innertube.playlists.YouTubePlaylists
import com.dewijones92.totum.queue.PlacementChooser
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.RunFromRow
import com.dewijones92.totum.queue.playFromHere
import com.dewijones92.totum.stars.LIKED_SOURCE
import com.dewijones92.totum.stars.LIKED_VIDEOS_BROWSE_ID
import com.dewijones92.totum.stars.STARRED_PLAYLIST
import com.dewijones92.totum.stars.STARRED_PLAYLIST_NAME
import com.dewijones92.totum.stars.Stars
import com.dewijones92.totum.stars.starredWithLikes
import com.dewijones92.totum.ui.common.toMediaItem
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One local playlist: its name + items, Play all, play-from, remove, rename, delete. */
class LocalPlaylistDetailViewModel(
    private val id: PlaylistId,
    private val store: LocalPlaylistStore,
    private val queue: PlaybackQueue,
    private val downloads: DownloadManager,
    private val stars: Stars? = null,
    accountLikes: YouTubePlaylists? = null,
    val playlistRemovals: PlaylistRemovals,
    private val filesElsewhere: StateFlow<Map<MediaItemId, String>> = MutableStateFlow(emptyMap()),
) : ViewModel() {

    val isStarred: Boolean = id == STARRED_PLAYLIST

    private val likes = accountLikes?.takeIf { isStarred }?.let { playlists ->
        PlaylistPages(playlists, LIKED_VIDEOS_BROWSE_ID, viewModelScope) { it.toMediaItem(LIKED_SOURCE) }
            .also { it.load() }
    }

    val canLoadMoreLikes: StateFlow<Boolean> = likesAre { it.next != null && !it.loadingMore }

    val likesLoadingMore: StateFlow<Boolean> = likesAre { it.loadingMore }

    val likesPageFailed: StateFlow<Boolean> = likesAre { it.nextPageFailed }

    val moreToRead: StateFlow<Boolean> = likesAre { it.next != null || it.loading || (it.error && !it.signedOut) }

    private fun likesAre(so: (PlaylistPages.State) -> Boolean): StateFlow<Boolean> =
        (likes?.state?.map(so) ?: flowOf(false))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

    fun loadMoreLikes() {
        likes?.loadMore()
    }

    val downloadStates: StateFlow<Map<MediaItemId, DownloadState>> = downloads.observeDownloads()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyMap())

    /** The last one it had, should another device delete the playlist while its page is open. */
    val name: StateFlow<String> = store.observePlaylists()
        .mapNotNull { list -> list.firstOrNull { it.id == id }?.name ?: STARRED_PLAYLIST_NAME.takeIf { isStarred } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), "")

    val items: StateFlow<List<PlayableItem>> = combine(
        store.observeItems(id),
        likes?.state?.map { it.videos } ?: flowOf(emptyList()),
    ) { local, liked -> starredWithLikes(local, liked) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    val offline: StateFlow<OfflineCount> = combine(items, downloads.observeStandings()) { now, states ->
        offlineCountOf(now.map { it.asMember }, states)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), OfflineCount.NONE)

    suspend fun everything(onFound: (Int) -> Unit): CollectionDownloads.Found {
        val here = store.observeItems(id).first()
        val pages = likes ?: return CollectionDownloads.Found(here)
        val walk = pages.everything { liked -> onFound(here.size + liked) }
        return CollectionDownloads.Found(
            starredWithLikes(here, walk.items),
            whole = walk.whole || (walk.items.isEmpty() && pages.state.value.signedOut),
        )
    }

    /** Without the files that only another device can play. */
    fun playable(): List<PlayableItem> {
        val elsewhere = filesElsewhere.value
        val here = items.value.filter { it.item.id !in elsewhere }
        if (here.size < items.value.size) {
            Diag.log("playlist", "dewidebug ${items.value.size - here.size} file(s) of another device are passed over")
        }
        return here
    }

    /** Queues the whole playlist as one removable run, placed where [placement] says. */
    fun playAll(placement: PlayPlacement = PlayPlacement.NOW) {
        queue.placeAll(placement, playable(), group())
    }

    /** Play from [item] to the end (the tapped item now, the rest queued as a run). */
    fun playFrom(item: PlayableItem, chooser: PlacementChooser? = null) {
        queue.playFromHere(
            chooser,
            "local playlist row",
            name.value,
            RunFromRow(playable(), item.item.id, group(), nowKeepsTheListAbove = false),
        )
    }

    /** The playlist as a queue group, so its run is labelled and removable together. */
    private fun group() = QueueGroup(id.value, name.value)

    data class Removed(val index: Int, val item: PlayableItem)

    private val removals = MutableSharedFlow<List<Removed>>(extraBufferCapacity = REMOVALS_HELD)
    val removed: SharedFlow<List<Removed>> = removals.asSharedFlow()

    fun remove(itemId: MediaItemId) = removeAll(listOf(itemId))

    fun removeAll(itemIds: List<MediaItemId>) {
        val current = items.value
        val taken = itemIds.mapNotNull { wanted ->
            current.indexOfFirst { it.item.id == wanted }.takeIf { it >= 0 }?.let { Removed(it, current[it]) }
        }.sortedBy { it.index }
        viewModelScope.launch {
            itemIds.forEach { itemId ->
                val starredItem = current.firstOrNull { it.item.id == itemId }
                if (stars != null && isStarred && starredItem != null) {
                    stars.setStarred(starredItem, false)
                    likes?.drop(itemId)
                } else {
                    store.removeItem(id, itemId)
                }
            }
            Diag.log("playlist", "dewidebug ${id.value}: removed ${taken.size} of ${itemIds.size}, undo offered")
            if (taken.isNotEmpty()) removals.emit(taken)
        }
    }

    fun restore(back: List<Removed>) {
        viewModelScope.launch {
            back.sortedBy { it.index }.forEach { (index, item) -> putBack(item, index) }
            Diag.log("playlist", "dewidebug ${id.value}: put ${back.size} removed item(s) back in their old places")
        }
    }

    private suspend fun putBack(item: PlayableItem, index: Int) {
        if (stars != null && isStarred) {
            stars.setStarred(item, true, index)
        } else {
            store.insertItem(id, item, index)
        }
    }

    fun deleteDownload(itemId: MediaItemId) {
        viewModelScope.launch { downloads.deleteSoon(itemId) }
    }

    fun rename(name: String) {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) viewModelScope.launch { store.rename(id, trimmed) }
    }

    fun delete(through: (List<LocalPlaylist>) -> Unit) =
        through(listOf(LocalPlaylist(id, name.value, items.value.size)))

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L
        private const val REMOVALS_HELD = 8

        fun factory(container: AppContainer, id: PlaylistId): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                LocalPlaylistDetailViewModel(
                    id = id,
                    store = container.localPlaylistStore,
                    queue = container.playbackQueue,
                    downloads = container.downloadManager,
                    stars = container.stars,
                    accountLikes = container.youTubePlaylists,
                    playlistRemovals = PlaylistRemovals(
                        container.localPlaylistStore,
                        container.applicationScope,
                        container.teller,
                    ),
                    filesElsewhere = container.sharedPlaylists.filesElsewhere,
                )
            }
        }
    }
}
