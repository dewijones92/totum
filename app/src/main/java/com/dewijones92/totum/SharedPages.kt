package com.dewijones92.totum

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.youTubeChannelUrl
import com.dewijones92.totum.data.channel.ChannelRepository
import com.dewijones92.totum.data.channel.ChannelVideosResult
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.youTubeChannelId
import com.dewijones92.totum.innertube.playlists.Playlist
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.ui.common.MusicPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface SharedPage {
    data class OfChannel(val source: MediaSource.VideoChannel) : SharedPage
    data class OfPlaylist(val playlist: Playlist, val music: Boolean) : SharedPage
    data class OfAlbum(val album: MusicPage.Album) : SharedPage
}

class SharedPages(
    private val channels: ChannelRepository,
    private val followed: () -> List<MediaSource.VideoChannel>,
    private val operations: Operations,
    private val locked: () -> Boolean,
    private val scope: CoroutineScope,
) {
    private val pending = MutableStateFlow<SharedPage?>(null)
    val requested: StateFlow<SharedPage?> = pending.asStateFlow()

    private var lookUp: Job? = null

    internal fun open(link: SharedLink.Channel, unnamed: String) {
        if (refusedByKidMode(link)) return
        lookUp?.cancel()
        val known = followedAt(link)
        if (known != null) {
            show(SharedPage.OfChannel(known), "a channel you follow, so nothing was looked up")
            return
        }
        lookUp = scope.launch {
            val name = link.name ?: unnamed
            operations.track("shared-channel:${link.url.value}", OperationKind.OPEN_PAGE, name) {
                val found = channels.fetchChannelVideos(link.url)
                val source = when (found) {
                    is ChannelVideosResult.Success -> found.asSource(link)
                    is ChannelVideosResult.Failure -> followedAt(link) ?: link.asSource(name)
                }
                if (!refusedByKidMode(link)) show(SharedPage.OfChannel(source), describe(found))
                when (found) {
                    is ChannelVideosResult.Success -> OperationEnd.Done(1)
                    is ChannelVideosResult.Failure -> OperationEnd.Failed(describe(found))
                }
            }
        }
    }

    internal fun open(link: SharedLink.Playlist) {
        if (refusedByKidMode(link)) return
        lookUp?.cancel()
        val playlist = Playlist(BROWSE_PREFIX + link.id, title = "", videoCountText = null, thumbnailUrl = null)
        show(SharedPage.OfPlaylist(playlist, link.music), "its page reads the name with the videos")
    }

    /** The album that [link] names, alone or beside a song. Nothing happens when it names none. */
    internal fun openAlbum(link: SharedLink, unnamed: String) {
        val id = link.albumPlaylistId ?: return
        if (refusedByKidMode(link)) return
        lookUp?.cancel()
        val album = MusicPage.Album(browseId = null, playlistId = id, title = unnamed)
        show(SharedPage.OfAlbum(album), "its page reads the name with the songs")
    }

    fun consumed() {
        pending.value = null
    }

    private fun followedAt(link: SharedLink.Channel): MediaSource.VideoChannel? =
        link.id?.let { id -> followed().firstOrNull { it.youTubeChannelId == id } }

    private fun show(page: SharedPage, how: String) {
        val what = when (page) {
            is SharedPage.OfChannel -> "channel ${page.source.channelUrl.value}"
            is SharedPage.OfPlaylist -> "playlist ${page.playlist.browseId} music=${page.music}"
            is SharedPage.OfAlbum -> "album ${page.album.playlistId}"
        }
        Diag.log(TAG, "dewidebug shared link opens the page of $what [$how]")
        pending.value = page
    }

    private fun refusedByKidMode(link: SharedLink): Boolean {
        if (!locked()) return false
        Diag.log(TAG, "dewidebug shared page refused: the phone is locked for a child [${link.label}]")
        return true
    }

    private fun describe(found: ChannelVideosResult): String = when (found) {
        is ChannelVideosResult.Success -> "looked up as ${found.channelId}"
        is ChannelVideosResult.Failure.Network -> "the look-up failed: ${found.detail}"
        is ChannelVideosResult.Failure.NotAChannel -> "the look-up found no uploads: ${found.detail}"
    }

    private fun ChannelVideosResult.Success.asSource(link: SharedLink.Channel): MediaSource.VideoChannel {
        val url = youTubeChannelUrl(link.id ?: channelId) ?: link.url
        return MediaSource.VideoChannel(SourceId(url.value), title, url)
    }

    private fun SharedLink.Channel.asSource(name: String) =
        MediaSource.VideoChannel(SourceId(url.value), name, url)

    private companion object {
        const val TAG = "share"
        const val BROWSE_PREFIX = "VL"
    }
}

internal fun sharedPagesOf(c: AppContainer) = SharedPages(
    channels = c.channelRepository,
    followed = { c.accountSubscriptions.channels.value },
    operations = c.operations,
    locked = { c.kidLock.locked.value },
    scope = c.applicationScope,
)

@Composable
fun AnswerSharedPages(pages: SharedPages, show: (SharedPage) -> Unit) {
    val asked by pages.requested.collectAsState()
    LaunchedEffect(asked) {
        asked?.let {
            show(it)
            pages.consumed()
        }
    }
}
