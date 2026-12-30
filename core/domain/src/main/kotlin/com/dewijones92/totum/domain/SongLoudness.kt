package com.dewijones92.totum.domain

import com.dewijones92.totum.common.StatedLoudness

public interface SongLoudness {

    public fun of(id: MediaItemId): Double?

    public fun learned(videoId: String, stated: List<StatedLoudness>, from: String)

    public object Unknown : SongLoudness {
        override fun of(id: MediaItemId): Double? = null

        override fun learned(videoId: String, stated: List<StatedLoudness>, from: String): Unit = Unit
    }
}

public fun SongLoudness.heldFor(item: MediaItem): Double? =
    if (item.listening == Listening.MUSIC) of(item.id) else null
