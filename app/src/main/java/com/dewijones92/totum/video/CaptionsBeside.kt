package com.dewijones92.totum.video

import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayRoute
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.pictureForSwitching

/** The captions of a stream whose file has none in it: from a file beside it, or kept for a copy at home. */
class CaptionsBeside(
    private val inAFile: suspend (MediaItem) -> List<SubtitleTrack> = { emptyList() },
    private val ofHomeCopy: suspend (PlayableItem) -> List<SubtitleTrack> = { emptyList() },
) {
    /** Nobody reads them where there is no picture. */
    suspend fun of(route: PlayRoute.AudioStream, queued: PlayableItem, withoutPicture: Boolean): List<SubtitleTrack> {
        if (withoutPicture) return emptyList()
        val readAtHome = route.fromHome && route.picture != Picture.NO && queued.pictureForSwitching == Picture.YES
        return inAFile(route.playable.item).ifEmpty { if (readAtHome) ofHomeCopy(queued) else emptyList() }
    }
}
