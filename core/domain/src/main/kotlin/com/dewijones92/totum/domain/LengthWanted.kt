package com.dewijones92.totum.domain

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.youTubeVideoId
import kotlin.time.Duration

public val MediaItem.lengthWatchUrl: HttpUrl?
    get() = mediaUrl?.takeIf { it.youTubeVideoId() == id.value }

public val MediaItem.wantsALength: Boolean
    get() = duration == null && contentKind != MediaContentKind.LIVE && lengthWatchUrl != null

/** Its kind is judged again with it: some shorts can be told only by their length. */
public fun MediaItem.withLength(length: Duration?): MediaItem = when {
    duration != null || length == null || !length.isPositive() -> this
    else -> copy(duration = length).asAShortIfItIsOne()
}
