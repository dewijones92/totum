package com.dewijones92.totum.ui.player

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.innertube.comments.Comment
import com.dewijones92.totum.innertube.comments.CommentSort
import com.dewijones92.totum.innertube.comments.CommentsResult
import com.dewijones92.totum.innertube.comments.RepliesResult
import com.dewijones92.totum.innertube.comments.YouTubeComments
import com.dewijones92.totum.ui.player.WatchViewModel.CommentsState
import com.dewijones92.totum.ui.player.WatchViewModel.RepliesState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class CommentsController(
    private val commentsSource: YouTubeComments,
    private val scope: CoroutineScope,
    private val memory: CommentsMemory = CommentsMemory(),
) {
    private val _comments = MutableStateFlow<CommentsState>(CommentsState.Loading)
    val comments: StateFlow<CommentsState> get() = _comments.asStateFlow()

    private val _replies = MutableStateFlow<Map<String, RepliesState>>(emptyMap())
    val replies: StateFlow<Map<String, RepliesState>> get() = _replies.asStateFlow()

    private var videoId: String? = null
    private var loadedFor: String? = null
    private var requestGeneration: Long = 0L
    private var repliesGeneration: Long = 0L

    fun bind(newVideoId: String) {
        if (newVideoId == videoId) return
        videoId = newVideoId
        loadedFor = null
        requestGeneration++
        repliesGeneration++
        _comments.value = CommentsState.Loading
        _replies.value = emptyMap()
    }

    fun load() {
        val id = videoId ?: return
        if (loadedFor == id) return
        loadedFor = id
        val cached = memory.get(id)
        if (cached != null) {
            if (cached.disabled) {
                Diag.log("watch", "restored disabled comments for $id from cache")
                _comments.value = CommentsState.Disabled
                _replies.value = emptyMap()
                return
            }
            val restored = cached.toLoadedState()
            if (restored != null) {
                Diag.log(
                    "watch",
                    "restored ${restored.comments.size} ${restored.sort.name.lowercase()} comments for $id from cache",
                )
                _comments.value = restored
                _replies.value = cached.expandedReplies()
                return
            }
        }
        fetchInitial(id)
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
            requestGeneration++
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
        val gen = requestGeneration
        val sort = current.sort
        _comments.value = current.copy(loadingMore = true, loadMoreError = false)
        scope.launch {
            val result = commentsSource.page(token)
            if (videoId != id || requestGeneration != gen) return@launch
            val latest = _comments.value as? CommentsState.Loaded ?: return@launch
            when (result) {
                is CommentsResult.Success -> {
                    val merged = dedupeComments(latest.comments, result.comments)
                    memory.update(id) { entry ->
                        entry.copy(
                            pages = entry.pages + (sort to CachedCommentsPage(merged, result.continuation)),
                        )
                    }
                    _comments.value = latest.copy(
                        comments = merged,
                        moreToken = result.continuation,
                        loadingMore = false,
                        loadMoreError = false,
                    )
                    Diag.log("watch", "loaded more comments for $id: ${merged.size} total")
                }
                CommentsResult.Disabled, is CommentsResult.Failure -> {
                    _comments.value = latest.copy(loadingMore = false, loadMoreError = true)
                    Diag.log("watch", "failed loading more comments for $id")
                }
            }
        }
    }

    fun toggleReplies(comment: Comment) {
        val id = videoId ?: return
        val token = comment.replyToken ?: return
        if (_replies.value.containsKey(comment.id)) {
            _replies.update { it - comment.id }
            memory.update(id) { it.copy(expandedReplyIds = it.expandedReplyIds - comment.id) }
            return
        }
        val cached = memory.get(id)?.cachedReplies?.get(comment.id)
        if (cached != null) {
            memory.update(id) { it.copy(expandedReplyIds = it.expandedReplyIds + comment.id) }
            _replies.update { it + (comment.id to cached) }
            return
        }
        fetchReplies(id, comment.id, token)
    }

    fun retryReplies(comment: Comment) {
        val id = videoId ?: return
        val token = comment.replyToken ?: return
        fetchReplies(id, comment.id, token)
    }

    fun loadMoreReplies(commentId: String) {
        val id = videoId ?: return
        val loaded = _replies.value[commentId] as? RepliesState.Loaded ?: return
        val token = loaded.moreToken ?: return
        if (loaded.loadingMore) return
        val gen = repliesGeneration
        _replies.update { it + (commentId to loaded.copy(loadingMore = true, loadMoreError = false)) }
        scope.launch {
            val result = commentsSource.repliesFor(token)
            if (videoId != id || repliesGeneration != gen) return@launch
            val latest = _replies.value[commentId] as? RepliesState.Loaded ?: return@launch
            val next = when (result) {
                is RepliesResult.Success -> {
                    val merged = dedupeComments(latest.replies, result.replies)
                    val updated = RepliesState.Loaded(merged, result.continuation)
                    memory.update(id) { it.copy(cachedReplies = it.cachedReplies + (commentId to updated)) }
                    updated
                }
                is RepliesResult.Failure -> latest.copy(loadingMore = false, loadMoreError = true)
            }
            _replies.update { it + (commentId to next) }
        }
    }

    private fun fetchInitial(id: String) {
        val gen = ++requestGeneration
        Diag.log("watch", "loading comments for $id")
        _comments.value = CommentsState.Loading
        _replies.value = emptyMap()
        scope.launch {
            val result = commentsSource.forVideo(id)
            if (videoId != id || requestGeneration != gen) return@launch
            _comments.value = applyCommentsResult(id, CommentSort.TOP, result, previous = null)
        }
    }

    private fun fetchSort(id: String, sort: CommentSort) {
        val gen = ++requestGeneration
        val token = memory.get(id)?.sortTokens?.get(sort)
        val previous = _comments.value as? CommentsState.Loaded
        if (previous != null) {
            _comments.value = previous.copy(
                sort = sort,
                switchingSort = true,
                sortError = false,
                loadingMore = false,
                loadMoreError = false,
            )
        } else {
            _comments.value = CommentsState.Loading
        }
        scope.launch {
            val result = if (token != null) commentsSource.page(token) else commentsSource.forVideo(id)
            if (videoId != id || requestGeneration != gen) return@launch
            _comments.value = applyCommentsResult(id, sort, result, previous = previous)
        }
    }

    private fun applyCommentsResult(
        id: String,
        sort: CommentSort,
        result: CommentsResult,
        previous: CommentsState.Loaded?,
    ): CommentsState = when (result) {
        is CommentsResult.Success -> {
            val deduped = dedupeComments(emptyList(), result.comments)
            val entry = memory.update(id) { existing ->
                existing.copy(
                    selectedSort = sort,
                    sortTokens = existing.sortTokens + result.sortTokens,
                    totalCountText = result.totalCountText ?: existing.totalCountText,
                    pages = existing.pages + (sort to CachedCommentsPage(deduped, result.continuation)),
                    disabled = false,
                )
            }
            requireNotNull(entry.toLoadedState(sort))
        }
        CommentsResult.Disabled -> {
            memory.update(id) { it.copy(disabled = true) }
            CommentsState.Disabled
        }
        is CommentsResult.Failure -> {
            if (previous != null) {
                previous.copy(
                    comments = emptyList(),
                    sort = sort,
                    moreToken = null,
                    loadingMore = false,
                    loadMoreError = false,
                    switchingSort = false,
                    sortError = true,
                )
            } else {
                CommentsState.Error
            }
        }
    }

    private fun fetchReplies(videoId: String, commentId: String, token: String) {
        val gen = repliesGeneration
        _replies.update { it + (commentId to RepliesState.Loading) }
        scope.launch {
            val result = commentsSource.repliesFor(token)
            if (this@CommentsController.videoId != videoId || repliesGeneration != gen) return@launch
            val stillOpen = _replies.value[commentId] == RepliesState.Loading
            val state = when (result) {
                is RepliesResult.Success -> {
                    val loaded = RepliesState.Loaded(
                        replies = dedupeComments(emptyList(), result.replies),
                        moreToken = result.continuation,
                    )
                    memory.update(videoId) { entry ->
                        val expanded = if (stillOpen) entry.expandedReplyIds + commentId else entry.expandedReplyIds
                        entry.copy(
                            cachedReplies = entry.cachedReplies + (commentId to loaded),
                            expandedReplyIds = expanded,
                        )
                    }
                    loaded
                }
                is RepliesResult.Failure -> RepliesState.Error
            }
            if (stillOpen) _replies.update { it + (commentId to state) }
        }
    }
}
