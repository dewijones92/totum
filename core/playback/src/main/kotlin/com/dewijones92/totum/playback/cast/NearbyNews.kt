package com.dewijones92.totum.playback.cast

import android.os.Bundle
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.NearbyConnection
import com.dewijones92.totum.playback.NearbyMiss
import com.dewijones92.totum.playback.PlaybackEvent

internal fun Bundle.nearbyConnection(): NearbyConnection? = getString(CastStatus.EXTRA_NEARBY_ID)?.let { id ->
    NearbyConnection(id, getInt(CastStatus.EXTRA_NEARBY_COUNT))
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
    )
}
