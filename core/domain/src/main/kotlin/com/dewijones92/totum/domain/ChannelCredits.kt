package com.dewijones92.totum.domain

private const val CREDIT_JOINER = " and "

public fun MediaItem.mayCreditSeveralChannels(): Boolean =
    pillar == MediaKind.VIDEO &&
        contentKind != MediaContentKind.MUSIC &&
        FollowedSources.nothingToFollow(this) == null &&
        author?.contains(CREDIT_JOINER) == true
