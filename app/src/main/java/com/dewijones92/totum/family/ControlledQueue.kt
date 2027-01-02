package com.dewijones92.totum.family

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.family.ControlledNow
import com.dewijones92.totum.data.family.ControlledPlayer
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** This device's own queue and player, for the phone that controls it. Whatever it does, it does here. */
class ControlledQueue(
    private val queue: PlaybackQueue,
    private val controller: PlaybackController,
    private val scope: CoroutineScope,
    private val around: Around = Around(),
) : ControlledPlayer {
    /** What this device is doing besides its queue. */
    class Around(
        val repeat: () -> RepeatMode = { RepeatMode.OFF },
        val gameOpen: () -> Boolean = { false },
        /** The home server's device that Play on… is set to here. */
        val sendsTo: () -> String? = { null },
    )

    private val waits = MutableStateFlow<MediaItemId?>(null)
    override val asked: StateFlow<MediaItemId?> = waits.asStateFlow()

    /** The queue begins only after the call to it returned, and by then the phone has its answer. */
    private fun isAsked(id: MediaItemId) {
        waits.value = id
        scope.launch {
            withTimeoutOrNull(STARTS_WITHIN_MS) {
                merge(
                    controller.state.filter { it?.itemId == id && it.goes },
                    queue.refusedTaps.filter { it.item == null || it.item.item.id == id },
                ).first()
            }
            waits.compareAndSet(id, null)
        }
    }

    private val PlaybackState.goes: Boolean get() = wantsToPlay && !hasEnded

    override fun now(): ControlledNow {
        val player = controller.state.value
        val snapshot = queue.state.value
        val currentId = snapshot.current?.item?.item?.id
        return ControlledNow(
            queue = snapshot,
            playing = player != null && player.goes && (currentId == null || player.itemId == currentId),
            starting = waits.value != null || queue.starting.value != null,
            positionMs = player?.positionMs ?: 0,
            durationMs = player?.durationMs,
            live = snapshot.current?.item?.item?.contentKind == MediaContentKind.LIVE,
            repeat = around.repeat(),
            through = controller.playsOn.value?.device,
            gameOpen = around.gameOpen(),
            sendsTo = around.sendsTo(),
        )
    }

    override fun change(edit: QueueEdit) {
        queue.edit(edit)
    }

    override fun add(items: List<PlayableItem>, group: QueueGroup?, next: Boolean) =
        if (next) {
            queue.playNextAll(items, group, local = true, byYou = false)
        } else {
            queue.enqueueAll(items, group, local = true, byYou = false)
        }

    override fun start(items: List<PlayableItem>, group: QueueGroup?, startAt: MediaItemId, atMs: Long?) {
        isAsked(startAt)
        queue.playAll(items, group, byYou = false, startAt = startAt, endsRepeatOne = true, local = true)
        if (atMs != null && atMs > 0) scope.launch { goTo(startAt, atMs) }
    }

    private suspend fun goTo(id: MediaItemId, atMs: Long) {
        val began = withTimeoutOrNull(STARTS_WITHIN_MS) {
            controller.state.first { it?.itemId == id && it.isPlaying }
        }
        if (began == null) return Diag.log("family", "dewidebug ${id.value} did not start, so it goes to no place")
        controller.seekTo(atMs)
    }

    override fun jumpTo(id: MediaItemId) {
        val at = queue.state.value.entries.indexOfFirst { it.item.item.id == id }
        if (at < 0) return
        isAsked(id)
        queue.jumpTo(at, byYou = false, expected = id)
    }

    override fun goOn() {
        if (controller.state.value != null) return controller.setPlaying(true)
        queue.state.value.current?.item?.item?.id?.let(::jumpTo)
    }

    override fun pause() = controller.setPlaying(false)

    override fun next() {
        scope.launch { queue.playNextInQueue() }
    }

    override fun previous() {
        scope.launch { queue.playPreviousInQueue() }
    }

    override fun seekTo(positionMs: Long) = controller.seekTo(positionMs)

    private companion object {
        const val STARTS_WITHIN_MS = 30_000L
    }
}
