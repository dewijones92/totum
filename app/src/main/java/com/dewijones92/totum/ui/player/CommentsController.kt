package com.dewijones92.totum.ui.player

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.innertube.comments.CommentSort
import com.dewijones92.totum.innertube.comments.CommentsResult
import com.dewijones92.totum.innertube.comments.YouTubeComments
import com.dewijones92.totum.ui.player.WatchViewModel.CommentsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class CommentsController(
    private val commentsSource: YouTubeComments,
    private val scope: CoroutineScope,
    private val memory: CommentsMemory = CommentsMemory(),
) {
    private val _comments = MutableStateFlow<CommentsState>(CommentsState.Loading)
    val comments: StateFlow<CommentsState> get() = _comments.asStateFlow()

    val replies = RepliesController(commentsSource, scope, memory)

    private var videoId: String? = null
    private var loadedFor: String? = null
    private var pageJob: Job? = null

    fun bind(newVideoId: String) {
        if (newVideoId == videoId) return
        videoId = newVideoId
        loadedFor = null
        pageJob?.cancel()
        replies.show(newVideoId, emptyMap())
        _comments.value = CommentsState.Loading
    }

    fun load() {
        val id = videoId ?: return
        if (loadedFor == id) return
        loadedFor = id
        val cached = memory.get(id)
        val restored = cached?.toLoadedState()
        if (cached == null || restored == null) {
            fetchInitial(id)
            return
        }
        Diag.log(
            "watch",
            "restored ${restored.comments.size} ${restored.sort.name.lowercase()} comments for $id from cache",
        )
        _comments.value = restored
        replies.show(id, cached.expandedReplies())
    }

    fun retry() {
        val id = videoId ?: return
        val current = _comments.value
        if (current is CommentsState.Loaded && current.sortError) {
            Diag.log("watch", "retrying ${current.sort.name.lowercase()} comments for $id")
            fetchSort(id, current.sort)
            return
        }
        Diag.log("watch", "retrying comments for $id")
        memory.remove(id)
        loadedFor = id
        fetchInitial(id)
    }

    fun selectSort(sort: CommentSort) {
        val id = videoId ?: return
        val current = _comments.value as? CommentsState.Loaded ?: return
        if (current.sort == sort && !current.sortError) return
        val cachedState = memory.get(id)?.toLoadedState(sort)
        if (cachedState != null) {
            memory.update(id) { it.copy(selectedSort = sort) }
            pageJob?.cancel()
            Diag.log("watch", "switched comments for $id to ${sort.name.lowercase()} from cache")
            _comments.value = cachedState
            return
        }
        Diag.log("watch", "switching comments for $id to ${sort.name.lowercase()}")
        fetchSort(id, sort)
    }

    fun loadMore() {
        val id = videoId ?: return
        val current = _comments.value as? CommentsState.Loaded ?: return
        val token = current.moreToken ?: return
        if (current.loadingMore || current.switchingSort) return
        val sort = current.sort
        _comments.value = current.copy(loadingMore = true, loadMoreError = false)
        pageJob = scope.launch {
            val result = stillWanted { commentsSource.page(token) }
            val latest = _comments.value as? CommentsState.Loaded ?: return@launch
            log("more ${sort.name.lowercase()} comments for $id", result)
            _comments.value = if (result is CommentsResult.Success) {
                val merged = dedupeComments(latest.comments, result.comments)
                val page = CachedCommentsPage(merged, result.continuation)
                memory.update(id) { it.copy(pages = it.pages + (sort to page)) }
                latest.copy(comments = merged, moreToken = result.continuation, loadingMore = false)
            } else {
                latest.copy(loadingMore = false, loadMoreError = true)
            }
        }
    }

    private fun fetchInitial(id: String) {
        Diag.log("watch", "loading comments for $id")
        replies.show(id, emptyMap())
        _comments.value = CommentsState.Loading
        pageJob?.cancel()
        pageJob = scope.launch {
            val result = stillWanted { commentsSource.forVideo(id) }
            _comments.value = applyCommentsResult(id, CommentSort.TOP, result, previous = null)
        }
    }

    private fun fetchSort(id: String, sort: CommentSort) {
        val token = memory.get(id)?.sortTokens?.get(sort)
        val previous = _comments.value as? CommentsState.Loaded
        _comments.value = previous?.copy(
            sort = sort,
            switchingSort = true,
            sortError = false,
            loadingMore = false,
            loadMoreError = false,
        ) ?: CommentsState.Loading
        pageJob?.cancel()
        pageJob = scope.launch {
            val result = stillWanted {
                if (token != null) commentsSource.page(token) else commentsSource.forVideo(id)
            }
            _comments.value = applyCommentsResult(id, sort, result, previous)
        }
    }

    private fun applyCommentsResult(
        id: String,
        sort: CommentSort,
        result: CommentsResult,
        previous: CommentsState.Loaded?,
    ): CommentsState {
        log("${sort.name.lowercase()} comments for $id", result)
        return when (result) {
            is CommentsResult.Success -> {
                val page = CachedCommentsPage(dedupeComments(emptyList(), result.comments), result.continuation)
                val entry = memory.update(id) { existing ->
                    existing.copy(
                        selectedSort = sort,
                        sortTokens = existing.sortTokens + result.sortTokens,
                        totalCountText = result.totalCountText ?: existing.totalCountText,
                        pages = existing.pages + (sort to page),
                    )
                }
                requireNotNull(entry.toLoadedState(sort))
            }
            CommentsResult.Disabled -> CommentsState.Disabled
            is CommentsResult.Failure -> previous?.copy(
                comments = emptyList(),
                sort = sort,
                moreToken = null,
                loadingMore = false,
                loadMoreError = false,
                switchingSort = false,
                sortError = true,
            ) ?: CommentsState.Error
        }
    }
}

internal suspend fun <T> stillWanted(ask: suspend () -> T): T =
    ask().also { currentCoroutineContext().ensureActive() }

private fun log(what: String, result: CommentsResult) {
    val outcome = when (result) {
        is CommentsResult.Success ->
            "${result.comments.size} came, another page=${result.continuation != null}, " +
                "sorts offered=${result.sortTokens.keys}, count=${result.totalCountText ?: "not said"}"
        CommentsResult.Disabled -> "turned off, or no comment section in the answer"
        is CommentsResult.Failure -> "failed: ${result.detail}"
    }
    Diag.log("watch", "dewidebug $what: $outcome")
}
