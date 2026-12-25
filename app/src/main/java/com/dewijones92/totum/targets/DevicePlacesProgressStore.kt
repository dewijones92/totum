package com.dewijones92.totum.targets

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackProgressStore

internal class DevicePlacesProgressStore(
    private val inner: PlaybackProgressStore,
    private val places: () -> PlacesFromDevices,
) : PlaybackProgressStore by inner {

    override suspend fun resumePositionMs(itemId: MediaItemId): Long? {
        places().aboutToStart(itemId.value)
        return resumePointForADevice(itemId)
    }

    suspend fun resumePointForADevice(itemId: MediaItemId): Long? =
        inner.resumePositionMs(itemId)?.also { places().tellStart(itemId.value, it) }

    override suspend fun watchedFurtherElsewhereMs(itemId: MediaItemId, playingAtMs: Long, pausedMs: Long?): Long? =
        places().furtherThan(itemId.value, playingAtMs, pausedMs)
            ?: inner.watchedFurtherElsewhereMs(itemId, playingAtMs, pausedMs)

    override suspend fun setPlayed(itemId: MediaItemId, played: Boolean) {
        inner.setPlayed(itemId, played)
        if (!played) places().reset(itemId.value)
    }
}
