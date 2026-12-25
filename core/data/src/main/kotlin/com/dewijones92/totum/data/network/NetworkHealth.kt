package com.dewijones92.totum.data.network

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

public enum class LinkQuality { GOOD, WEAK, NONE }

public data class LinkHealth(val quality: LinkQuality, val metered: Boolean) {
    public val online: Boolean get() = quality != LinkQuality.NONE

    public val weak: Boolean get() = quality == LinkQuality.WEAK
}

public enum class LinkTrouble {
    CONNECTION_LOST,
    STREAM_UNREACHABLE,
    PLAYBACK_STALL,
    DOWNLOAD_NETWORK_FAILURE,
}

public data class LinkObservation(val online: Boolean, val metered: Boolean, val downstreamKbps: Int?) {
    public companion object {
        /** Metered, because not knowing must never spend mobile data. */
        public val NO_LINK: LinkObservation = LinkObservation(online = false, metered = true, downstreamKbps = null)
    }
}

/**
 * How good the connection is right now, in one place, for every pillar and every caller.
 *
 * [LinkQuality.NONE] is the raw "no usable connection" answer and is never delayed. [LinkQuality.WEAK] is
 * a judgement from the evidence the app already has (the link's own bandwidth estimate, and the
 * troubles it has met lately) and is held by hysteresis so it does not flap. Nothing here starts a
 * request, so asking is free.
 */
public interface NetworkHealth {

    /** A fresh look at the connection. Whatever spends or saves mobile data asks this at the moment it decides. */
    public fun now(): LinkHealth

    /** A fresh look first, then each change. The looks after the first are shared by everybody who listens. */
    public fun changes(): Flow<LinkHealth>

    public fun noteTrouble(trouble: LinkTrouble)

    public companion object {
        public val ALWAYS_GOOD: NetworkHealth = object : NetworkHealth {
            override fun now(): LinkHealth = LinkHealth(LinkQuality.GOOD, metered = false)

            override fun changes(): Flow<LinkHealth> = emptyFlow()

            override fun noteTrouble(trouble: LinkTrouble) = Unit
        }
    }
}
