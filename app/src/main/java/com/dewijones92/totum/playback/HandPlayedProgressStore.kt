package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId

internal class HandPlayedProgressStore(
    private val inner: PlaybackProgressStore,
    private val resetPlayer: (MediaItemId) -> Unit,
    private val resetTargets: (MediaItemId) -> Unit,
) : PlaybackProgressStore by inner {

    override suspend fun setPlayed(itemId: MediaItemId, played: Boolean) {
        if (!played) {
            Diag.log(
                "progress",
                "dewidebug ${itemId.value} marked unplayed by hand; resetting active playback and saved place",
            )
            resetPlayer(itemId)
            resetTargets(itemId)
        }
        inner.setPlayed(itemId, played)
    }
}
