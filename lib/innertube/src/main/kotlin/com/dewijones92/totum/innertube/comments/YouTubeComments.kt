package com.dewijones92.totum.innertube.comments

public interface YouTubeComments {
    public suspend fun forVideo(videoId: String): CommentsResult

    public suspend fun page(token: String): CommentsResult

    public suspend fun repliesFor(token: String): RepliesResult
}

public sealed interface CommentsResult {
    public data class Success(
        val comments: List<Comment>,
        val continuation: String? = null,
        val sortTokens: Map<CommentSort, String> = emptyMap(),
        val totalCountText: String? = null,
    ) : CommentsResult

    public data object Disabled : CommentsResult

    public data class Failure(val detail: String) : CommentsResult
}

public sealed interface RepliesResult {
    public data class Success(val replies: List<Comment>, val continuation: String?) : RepliesResult

    public data class Failure(val detail: String) : RepliesResult
}
