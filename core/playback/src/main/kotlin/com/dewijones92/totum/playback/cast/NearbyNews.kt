package com.dewijones92.totum.playback.cast

import android.os.Bundle
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.NearbyConnection
import com.dewijones92.totum.playback.NearbyMiss
import com.dewijones92.totum.playback.PlaybackEvent
import com.dewijones92.totum.playback.ScreenTarget
import com.dewijones92.totum.playback.WentAway

internal fun Bundle.nearbyConnection(): NearbyConnection? = getString(CastStatus.EXTRA_NEARBY_ID)?.let { id ->
    NearbyConnection(id, getInt(CastStatus.EXTRA_NEARBY_COUNT))
}

/** Null for a device without a screen. */
internal fun Bundle.nearbyScreen(): ScreenTarget? {
    val id = getString(CastStatus.EXTRA_NEARBY_ID) ?: return null
    val name = getString(CastStatus.EXTRA_NEARBY_DEVICE) ?: return null
    return ScreenTarget(id, name).takeIf { getBoolean(CastStatus.EXTRA_CAST_SHOWS_PICTURES, true) }
}

internal fun Bundle.nearbyMiss(): NearbyMiss? = getString(CastStatus.EXTRA_NEARBY_MISSED_ID)?.let { id ->
    NearbyMiss(id, getInt(CastStatus.EXTRA_NEARBY_MISSED_COUNT))
}

internal fun Bundle.newRefusalThere(counted: RisingCount): PlaybackEvent.RefusedThere? {
    if (!counted.rose(getInt(CastStatus.EXTRA_NEARBY_REFUSALS))) return null
    val id = getString(CastStatus.EXTRA_NEARBY_REFUSED_ITEM) ?: return null
    return PlaybackEvent.RefusedThere(
        itemId = MediaItemId(id),
        atMs = getLong(CastStatus.EXTRA_NEARBY_REFUSED_AT),
        device = getString(CastStatus.EXTRA_NEARBY_DEVICE),
        reason = getString(CastStatus.EXTRA_NEARBY_REFUSED_REASON).orEmpty(),
        mayMoveOn = getBoolean(CastStatus.EXTRA_NEARBY_REFUSED_MOVES_ON),
        fileIsGone = getBoolean(CastStatus.EXTRA_NEARBY_REFUSED_FILE_GONE),
        wantsANewAddress = getBoolean(CastStatus.EXTRA_NEARBY_REFUSED_RAN_OUT),
        isPaused = getBoolean(CastStatus.EXTRA_NEARBY_REFUSED_PAUSED),
    )
}

internal class GoneDevice(val name: String, val itemId: String, val atMs: Long, val wasOver: Boolean)

internal fun Bundle.wentAway(): WentAway? = getString(CastStatus.EXTRA_GONE_ITEM)?.let { id ->
    WentAway(
        device = getString(CastStatus.EXTRA_GONE_DEVICE).orEmpty(),
        itemId = MediaItemId(id),
        atMs = getLong(CastStatus.EXTRA_GONE_AT),
        wasOver = getBoolean(CastStatus.EXTRA_GONE_OVER),
        count = getInt(CastStatus.EXTRA_GONE_COUNT),
    )
}
