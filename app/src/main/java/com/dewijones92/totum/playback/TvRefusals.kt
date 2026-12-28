package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.QueueNotice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch

internal class TvRefusals(
    private val events: Flow<PlaybackEvent>,
    private val queue: PlaybackQueue,
    private val isEnabled: () -> Boolean,
    private val sleepsAfter: (MediaItemId) -> Boolean,
    private val scope: CoroutineScope,
) {
    fun start() {
        scope.launch {
            events.filterIsInstance<PlaybackEvent.RefusedThere>().collect(::moveOnPast)
        }
    }

    private suspend fun moveOnPast(refused: PlaybackEvent.RefusedThere) {
        val item = queue.nowPlaying.value?.takeIf { it.item.id == refused.itemId }
        val why = if (item == null) "something else was chosen since" else whyItWaits(refused)
        val moved = why == null && queue.playNextInQueue()
        Diag.log(
            "advance",
            "${refused.itemId.value} would not play on the device at ${refused.atMs}ms (${refused.reason}) -> " +
                if (moved) "the queue goes on" else "it waits here: ${why ?: "nothing else in the queue would play"}",
        )
        if (moved && item != null) {
            queue.announce(
                if (refused.fileIsGone) {
                    QueueNotice.FileIsGone(item)
                } else {
                    QueueNotice.WouldNotPlayThere(item, refused.device, refused.reason)
                },
            )
        }
    }

    private fun whyItWaits(refused: PlaybackEvent.RefusedThere): String? = when {
        !refused.mayMoveOn -> "nothing has played on this device yet, or two in a row failed"
        !isEnabled() -> "auto-play next is off"
        sleepsAfter(refused.itemId) -> "the sleep timer stops after it"
        else -> null
    }
}
