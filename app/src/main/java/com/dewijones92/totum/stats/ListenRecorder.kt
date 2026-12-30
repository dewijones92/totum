package com.dewijones92.totum.stats

import android.os.SystemClock
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.Listening
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.listening
import com.dewijones92.totum.music.withoutEndlessMark
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackEvent
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.queue.PlaybackQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

class ListenRecorder(
    private val controller: PlaybackController,
    private val queue: PlaybackQueue,
    private val log: StatsLog,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val ticks: () -> Long = SystemClock::elapsedRealtime,
) {
    private var play: StatEvent.Listen? = null
    private var lastTick: Long? = null
    private var sinceSave = 0L

    fun start() {
        scope.launch {
            log.pending()?.let { text ->
                runCatching { StatsCodec.read(sequenceOf(text)).events.single() as StatEvent.Listen }
                    .onSuccess { recovered ->
                        Diag.log(
                            TAG,
                            "recovered a play cut off by the process ending: ${recovered.toldTitle} " +
                                "${recovered.heardMs}ms",
                        )
                        log.record(recovered)
                    }
                    .onFailure { Diag.warn(TAG, "dewidebug stats dropped an unreadable play in progress", it) }
                log.savePending(null)
            }
            launch {
                controller.events.collect {
                    if (it is PlaybackEvent.Ended && it.itemId.value == play?.itemId) {
                        finish(
                            "it ended"
                        )
                    }
                }
            }
            while (isActive) {
                tick(controller.state.value)
                untilTheNextTick()
            }
        }
    }

    /** After a wait the ticks keep to whole seconds from the last one, so a pause changes no play's time. */
    private suspend fun untilTheNextTick() {
        if (hasWorkForATick(controller.state.value)) return delay(TICK_MS)
        val from = lastTick ?: ticks()
        controller.state.first { hasWorkForATick(it) }
        val slept = ticks() - from
        val intoTheSecond = slept % TICK_MS
        delay(TICK_MS - intoTheSecond)
        lastTick = from + slept - intoTheSecond
    }

    private fun hasWorkForATick(state: PlaybackState?): Boolean =
        state != null && (state.isPlaying || play.let { it != null && it.itemId != state.itemId.value })

    private fun tick(state: PlaybackState?) {
        val at = ticks()
        val elapsed = lastTick?.let { at - it } ?: 0L
        lastTick = at
        if (state == null) return
        if (play?.itemId != state.itemId.value) {
            finish("the item changed")
            if (state.isPlaying) play = begin(state)
            return
        }
        val current = play ?: return
        if (!state.isPlaying) return
        play = current.copy(
            heardMs = current.heardMs + elapsed.coerceIn(0, MAX_STEP_MS),
            watched = current.watched || state.hasVideo,
            durationMs = state.durationMs ?: current.durationMs,
        )
        sinceSave += elapsed
        if (sinceSave >= SAVE_EVERY_MS) {
            sinceSave = 0
            log.savePending(play?.let(StatsCodec::line))
        }
    }

    private fun begin(state: PlaybackState): StatEvent.Listen {
        val item = queue.state.value.entries.firstOrNull { it.item.item.id == state.itemId }?.item?.item
        val kind = when {
            item?.listening == Listening.MUSIC -> ListenKind.MUSIC
            state.kind == MediaKind.PODCAST -> ListenKind.PODCAST
            else -> ListenKind.VIDEO
        }
        val title = item?.title ?: state.realTitle ?: state.title
        val told = KaraokeIds.toldName(state.itemId.value, title)
        Diag.log(TAG, "listen began: $told as $kind (queued=${item != null})")
        return StatEvent.Listen(
            at = now(),
            playId = UUID.randomUUID().toString(),
            itemId = state.itemId.value,
            title = title,
            author = item?.author ?: state.artist,
            source = item?.author ?: state.artist?.withoutEndlessMark(),
            album = item?.album?.title,
            kind = kind,
            watched = state.hasVideo,
            heardMs = 0,
            durationMs = state.durationMs,
        )
    }

    private fun finish(why: String) {
        val done = play ?: return
        play = null
        sinceSave = 0
        log.savePending(null)
        if (done.heardMs <= 0) return
        log.record(done)
        Diag.log(
            TAG,
            "listen ended ($why): ${done.toldTitle} heard ${done.heardMs}ms of ${done.durationMs}ms, " +
                "counts=${done.counts}",
        )
    }

    private companion object {
        const val TAG = "stats"
        const val TICK_MS = 1_000L
        const val SAVE_EVERY_MS = 30_000L
        const val MAX_STEP_MS = 5_000L
    }
}

private val StatEvent.Listen.toldTitle: String get() = KaraokeIds.toldName(itemId, title)
