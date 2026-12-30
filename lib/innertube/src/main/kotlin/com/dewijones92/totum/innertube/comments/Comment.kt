package com.dewijones92.totum.innertube.comments

import com.dewijones92.totum.common.HttpUrl

public enum class CommentSort {
    TOP,
    NEWEST,
}

public data class Comment(
    val id: String,
    val author: String,
    val authorAvatarUrl: HttpUrl?,
    val text: String,
    val publishedTime: String?,
    val likeCount: String?,
    val replyCount: Int,
    val isCreator: Boolean,
    val isVerified: Boolean,
    val replyToken: String? = null,
    val isPinned: Boolean = false,
    val isHearted: Boolean = false,
    val isEdited: Boolean = false,
    val replyCountText: String? = null,
)
