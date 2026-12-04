package com.dewijones92.totum.durations

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.queue.PlaybackQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

class LengthsFromPlayback(
    private val state: Flow<PlaybackState?>,
    private val itemOf: (MediaItemId) -> MediaItem?,
    private val backfill: LengthBackfill,
    private val scope: CoroutineScope,
) {
    fun start() {
        scope.launch {
            state.filterNotNull()
                .map { playing -> playing.takeUnless { it.live }?.durationMs?.let { playing.itemId to it } }
                .distinctUntilChanged()
                .collect { heard -> heard?.let { (id, ms) -> learn(id, ms) } }
        }
    }

    private suspend fun learn(id: MediaItemId, durationMs: Long) {
        val item = itemOf(id)
        if (item == null) {
            Diag.log(TAG, "dewidebug durations: the player says ${id.value} is ${durationMs}ms; it is not in the queue")
            return
        }
        if (item.duration != null) return
        backfill.learn(item, durationMs.milliseconds, via = "the player")
    }

    private companion object {
        const val TAG = "durations"
    }
}

internal fun startLearningLengthsFromPlayback(
    playback: PlaybackController,
    queue: PlaybackQueue,
    backfill: LengthBackfill,
    scope: CoroutineScope,
) {
    LengthsFromPlayback(
        state = playback.state,
        itemOf = { id -> queue.state.value.entries.firstOrNull { it.item.item.id == id }?.item?.item },
        backfill = backfill,
        scope = scope,
    ).start()
}
