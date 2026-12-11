package com.dewijones92.totum.moments

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.moments.Moment
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.canonicalItemId
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.playback.Chosen
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackProgressStore
import com.dewijones92.totum.queue.PlaybackQueue

class MomentActions(
    private val controller: PlaybackController,
    private val queue: PlaybackQueue,
    private val progress: PlaybackProgressStore,
) {
    suspend fun play(item: MediaItem, moment: Moment, from: String): Boolean {
        val playing = controller.state.value?.itemId?.value?.let(::canonicalItemId)
        if (playing == moment.itemId) {
            Diag.log(
                TAG,
                "dewidebug moment \"${moment.label}\" ($from): ${item.id.value} is playing, " +
                    "seeking to ${moment.positionMs}ms",
            )
            controller.seekTo(moment.positionMs)
            return true
        }
        val playable = item.toPlayableOrNull()
        if (playable == null) {
            Diag.warn(TAG, "dewidebug moment \"${moment.label}\" ($from): ${item.id.value} has nothing playable")
            return false
        }
        Diag.log(
            TAG,
            "dewidebug moment \"${moment.label}\" ($from): ${item.id.value} is not playing [playing=$playing], " +
                "resuming point set to ${moment.positionMs}ms and playing it",
        )
        progress.save(item.id, moment.positionMs, null, Chosen.BY_SEEKING)
        return queue.playNow(playable)
    }

    private companion object {
        const val TAG = "moments"
    }
}
