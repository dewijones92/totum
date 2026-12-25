package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackProgressStore
import com.dewijones92.totum.queue.RandomStarts

internal class DevicePlacesProgressStore(
    private val inner: PlaybackProgressStore,
    private val places: () -> PlacesFromDevices,
) : PlaybackProgressStore by inner {

    override suspend fun resumePositionMs(itemId: MediaItemId): Long? {
        places().aboutToStart(itemId.value)
        return ownPlace(itemId).also { places().starts.startsAt(itemId.value, it) }
    }

    suspend fun resumePointForADevice(itemId: MediaItemId): Long? =
        places().whereADeviceStarts(itemId.value) ?: ownPlace(itemId)

    private suspend fun ownPlace(itemId: MediaItemId): Long? = inner.resumePositionMs(itemId)?.also { at ->
        places().deviceOf(itemId.value, at)?.let { from ->
            val asked = "${itemId.value} is asked where it resumes"
            Diag.log("targets", "dewidebug device-place: $asked: ${at}ms, from $from")
        }
    }

    override suspend fun watchedFurtherElsewhereMs(itemId: MediaItemId, playingAtMs: Long, pausedMs: Long?): Long? =
        places().furtherThan(itemId.value, playingAtMs, pausedMs)
            ?: inner.watchedFurtherElsewhereMs(itemId, playingAtMs, pausedMs)

    override suspend fun setPlayed(itemId: MediaItemId, played: Boolean) {
        inner.setPlayed(itemId, played)
        if (!played) places().reset(itemId.value)
    }
}

internal suspend fun RandomStarts.startOnADevice(itemId: MediaItemId, saved: DevicePlacesProgressStore): Long? =
    peek(itemId) ?: saved.resumePointForADevice(itemId)
