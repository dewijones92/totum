package com.dewijones92.totum.innertube.comments.fake

import com.dewijones92.totum.innertube.comments.CommentsResult
import com.dewijones92.totum.innertube.comments.RepliesResult
import com.dewijones92.totum.innertube.comments.YouTubeComments

public class FakeYouTubeComments(
    public var result: CommentsResult = CommentsResult.Success(emptyList()),
    public var replies: RepliesResult = RepliesResult.Success(emptyList(), null),
    public var resultsByVideo: MutableMap<String, CommentsResult> = mutableMapOf(),
    public var pages: MutableMap<String, CommentsResult> = mutableMapOf(),
    public var repliesByToken: MutableMap<String, RepliesResult> = mutableMapOf(),
) : YouTubeComments {
    public val videoRequests: MutableList<String> = mutableListOf()
    public val pageRequests: MutableList<String> = mutableListOf()
    public val replyRequests: MutableList<String> = mutableListOf()

    override suspend fun forVideo(videoId: String): CommentsResult {
        videoRequests += videoId
        return resultsByVideo[videoId] ?: result
    }

    override suspend fun page(token: String): CommentsResult {
        pageRequests += token
        return pages[token] ?: result
    }

    override suspend fun repliesFor(token: String): RepliesResult {
        replyRequests += token
        return repliesByToken[token] ?: replies
    }
}
