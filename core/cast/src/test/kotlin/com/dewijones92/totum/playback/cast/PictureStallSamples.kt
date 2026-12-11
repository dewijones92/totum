package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.cast.PictureStallJudge.Sample

internal fun phone(
    at: Long,
    rendered: Int,
    dropped: Int,
    playing: Boolean = true,
    buffering: Boolean = false,
    hasVideo: Boolean = true,
    shown: Boolean = true,
    onScreen: Boolean = true,
    skipped: Int? = null,
    ahead: Long? = null,
) = Sample(
    atMs = at,
    playing = playing,
    buffering = buffering,
    positionMs = at,
    hasVideo = hasVideo,
    shown = shown,
    onScreen = onScreen,
    rendered = rendered,
    droppedLate = dropped,
    skipped = skipped,
    aheadMs = ahead,
)

internal fun pi(at: Long, position: Long?, playing: Boolean = true, buffering: Boolean = false) =
    Sample(atMs = at, playing = playing, buffering = buffering, positionMs = position)
