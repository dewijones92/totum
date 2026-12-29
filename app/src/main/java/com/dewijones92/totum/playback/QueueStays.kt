package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.flow.StateFlow

/** The item that is over and that the queue stays at only because auto-play next is off, and the way to go on. */
class QueueStays(
    val after: StateFlow<MediaItemId?>,
    private val setAutoPlayNext: (Boolean) -> Unit,
    private val goOn: () -> Unit,
) {
    fun turnOnAndGoOn() {
        Diag.log("advance", "dewidebug auto-play next is turned on after ${after.value?.value}, and the queue goes on")
        setAutoPlayNext(true)
        goOn()
    }
}

/** Not when something else stops it too, and not when nothing would follow. */
internal fun staysOnlyForAutoPlay(
    ended: MediaItemId,
    inputs: NextLineInputs,
    passOver: (PlayableItem) -> String?,
): Boolean {
    if (inputs.autoPlay || inputs.playing?.id != ended || inputs.sleepStopsAfter == ended) return false
    return inputs.repeat.reshuffles || nextLineOf(inputs.copy(autoPlay = true), passOver) !is NextLine.Unknown
}
