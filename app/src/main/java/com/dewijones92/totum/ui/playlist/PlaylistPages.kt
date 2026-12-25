package com.dewijones92.totum.ui.playlist

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageAnswer
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.common.PageWalk
import com.dewijones92.totum.common.walkPages
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.innertube.feeds.FeedVideo
import com.dewijones92.totum.innertube.playlists.PlaylistVideosResult
import com.dewijones92.totum.innertube.playlists.YouTubePlaylists
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PlaylistPages(
    private val playlists: YouTubePlaylists,
    private val browseId: String,
    private val scope: CoroutineScope,
    private val listed: (FeedVideo) -> MediaItem,
) {
    data class State(
        val videos: List<MediaItem> = emptyList(),
        val loading: Boolean = true,
        val error: Boolean = false,
        val next: PageToken? = null,
        val loadingMore: Boolean = false,
        val nextPageFailed: Boolean = false,
        val signedOut: Boolean = false,
        val title: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun load() {
        scope.launch {
            _state.update { it.copy(loading = true, error = false) }
            try {
                _state.value = firstPage()
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    suspend fun refreshed(): Boolean {
        val fresh = firstPage().takeIf { !it.error } ?: return false
        _state.value = fresh
        return true
    }

    private suspend fun firstPage(): State = when (val result = playlists.videosIn(browseId)) {
        is PlaylistVideosResult.Success -> State(
            videos = result.page.items.map(listed).distinctBy { it.id },
            loading = false,
            next = result.page.next,
            title = result.title,
        ).also { Diag.log("feed", "playlist $browseId loaded ${it.videos.size} item(s), more=${result.page.hasMore}") }

        else -> State(
            videos = _state.value.videos,
            loading = false,
            error = true,
            signedOut = result is PlaylistVideosResult.SignedOut,
            title = _state.value.title,
        ).also { Diag.warn("feed", "playlist $browseId failed to load: $result") }
    }

    fun drop(id: MediaItemId) {
        _state.update { had -> had.copy(videos = had.videos.filter { it.id != id }) }
    }

    suspend fun everything(onFound: (Int) -> Unit = {}): PageWalk<MediaItem> {
        val had = _state.first { !it.loading && !it.loadingMore }
        _state.update { it.copy(loadingMore = true) }
        try {
            val walk = walkPages(
                key = MediaItem::id,
                page = ::pageAfter,
                from = Page(had.videos, had.next).takeIf { !had.error },
                onProgress = onFound,
            )
            Diag.log(
                "feed",
                "dewidebug playlist $browseId read on from ${had.videos.size} to ${walk.items.size} item(s), " +
                    "stopped at ${walk.stopped}, whole=${walk.whole}",
            )
            val known = had.videos.mapTo(HashSet()) { it.id }
            val fresh = walk.items.filter { it.id !in known }
            _state.update { now ->
                now.copy(
                    videos = (now.videos + fresh).distinctBy { it.id },
                    next = walk.next,
                    error = now.error && walk.items.isEmpty(),
                    nextPageFailed = walk.failed,
                )
            }
            return walk
        } finally {
            _state.update { it.copy(loadingMore = false) }
        }
    }

    private suspend fun pageAfter(token: PageToken?): PageAnswer<MediaItem> {
        val result = playlists.videosIn(browseId, token)
        // The latest answer decides: someone who has signed in since the page opened is not signed out.
        _state.update { it.copy(signedOut = result is PlaylistVideosResult.SignedOut) }
        return when (result) {
            is PlaylistVideosResult.Success -> PageAnswer.Got(result.page.map(listed))
            PlaylistVideosResult.SignedOut -> PageAnswer.Failed(SIGNED_OUT)
            is PlaylistVideosResult.Failure -> PageAnswer.Failed(result.detail)
        }
    }

    fun loadMore() {
        val current = _state.value
        val after = current.next ?: return
        if (current.loadingMore || current.loading) return
        _state.update { it.copy(loadingMore = true, nextPageFailed = false) }
        scope.launch {
            try {
                when (val answer = pageAfter(after)) {
                    is PageAnswer.Got -> _state.update { had ->
                        Diag.log(
                            "feed",
                            "playlist $browseId page +${answer.page.items.size} (had ${had.videos.size}) " +
                                "more=${answer.page.hasMore}",
                        )
                        had.copy(
                            videos = (had.videos + answer.page.items).distinctBy { it.id },
                            next = answer.page.next,
                            loadingMore = false,
                        )
                    }
                    is PageAnswer.Failed -> {
                        Diag.warn("feed", "playlist $browseId page failed (${answer.why}); try again offered")
                        _state.update { it.copy(nextPageFailed = true) }
                    }
                }
            } finally {
                _state.update { it.copy(loadingMore = false) }
            }
        }
    }

    private companion object {
        const val SIGNED_OUT = "signed out"
    }
}
