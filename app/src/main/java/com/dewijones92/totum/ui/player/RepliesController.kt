package com.dewijones92.totum.ui.player

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.innertube.comments.Comment
import com.dewijones92.totum.innertube.comments.RepliesResult
import com.dewijones92.totum.innertube.comments.YouTubeComments
import com.dewijones92.totum.ui.player.WatchViewModel.RepliesState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class RepliesController(
    private val commentsSource: YouTubeComments,
    private val scope: CoroutineScope,
    private val memory: CommentsMemory,
) {
    private val _threads = MutableStateFlow<Map<String, RepliesState>>(emptyMap())
    val threads: StateFlow<Map<String, RepliesState>> get() = _threads.asStateFlow()

    private var videoId: String? = null
    private val jobs = mutableMapOf<String, Job>()

    fun show(newVideoId: String, open: Map<String, RepliesState>) {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        videoId = newVideoId
        _threads.value = open
    }

    fun toggle(comment: Comment) {
        val id = videoId ?: return
        val token = comment.replyToken ?: return
        if (_threads.value.containsKey(comment.id)) {
            _threads.update { it - comment.id }
            memory.update(id) { it.copy(expandedReplyIds = it.expandedReplyIds - comment.id) }
            return
        }
        val entry = memory.update(id) { it.copy(expandedReplyIds = it.expandedReplyIds + comment.id) }
        val cached = entry.cachedReplies[comment.id]
        if (cached == null) {
            fetch(id, comment.id, token)
        } else {
            _threads.update { it + (comment.id to cached.copy(loadingMore = asking(comment.id))) }
        }
    }

    fun retry(comment: Comment) {
        val id = videoId ?: return
        val token = comment.replyToken ?: return
        fetch(id, comment.id, token)
    }

    fun loadMore(commentId: String) {
        val id = videoId ?: return
        val loaded = _threads.value[commentId] as? RepliesState.Loaded ?: return
        val token = loaded.moreToken ?: return
        if (loaded.loadingMore) return
        _threads.update { it + (commentId to loaded.copy(loadingMore = true, loadMoreError = false)) }
        jobs[commentId] = scope.launch {
            val result = stillWanted { commentsSource.repliesFor(token) }
            log("more replies to $commentId on $id", result)
            val next = when (result) {
                is RepliesResult.Success -> keep(id, commentId, loaded.replies, result)
                is RepliesResult.Failure -> loaded.copy(loadMoreError = true)
            }
            showIfOpen(commentId, next)
        }
    }

    private fun fetch(id: String, commentId: String, token: String) {
        _threads.update { it + (commentId to RepliesState.Loading) }
        if (asking(commentId)) return
        jobs[commentId] = scope.launch {
            val result = stillWanted { commentsSource.repliesFor(token) }
            log("replies to $commentId on $id", result)
            val next = when (result) {
                is RepliesResult.Success -> keep(id, commentId, emptyList(), result)
                is RepliesResult.Failure -> RepliesState.Error
            }
            showIfOpen(commentId, next)
        }
    }

    private fun asking(commentId: String): Boolean = jobs[commentId]?.isActive == true

    private fun showIfOpen(commentId: String, state: RepliesState) =
        _threads.update { if (commentId in it) it + (commentId to state) else it }

    private fun keep(
        id: String,
        commentId: String,
        before: List<Comment>,
        result: RepliesResult.Success,
    ): RepliesState.Loaded {
        val kept = RepliesState.Loaded(dedupeComments(before, result.replies), result.continuation)
        memory.update(id) { it.copy(cachedReplies = it.cachedReplies + (commentId to kept)) }
        return kept
    }
}

private fun log(what: String, result: RepliesResult) {
    val outcome = when (result) {
        is RepliesResult.Success -> "${result.replies.size} came, another page=${result.continuation != null}"
        is RepliesResult.Failure -> "failed: ${result.detail}"
    }
    Diag.log("watch", "dewidebug $what: $outcome")
}
