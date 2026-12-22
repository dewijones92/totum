package com.dewijones92.totum.screens

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.domain.ItemShield
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.playback.cast.ScreenQueue
import com.dewijones92.totum.playback.cast.ScreenQueuePage
import com.dewijones92.totum.playback.cast.ScreenQueueRow
import com.dewijones92.totum.playback.cast.ScreenRowPlayed
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.ui.common.formatClock
import com.dewijones92.totum.ui.common.mediaItemFacts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

class PhoneScreenQueue(
    private val queue: PlaybackQueue,
    private val playStates: () -> Map<MediaItemId, PlayState>,
    scope: CoroutineScope,
    private val shield: ItemShield = ItemShields,
    private val now: () -> Instant = Instant::now,
) : ScreenQueue {
    private val version = AtomicLong()

    init {
        scope.launch { queue.state.collect { version.incrementAndGet() } }
    }

    override fun version(): Long = version.get()

    override fun page(from: Int?, count: Int): ScreenQueuePage {
        val snapshot = queue.state.value
        val entries = snapshot.entries
        val current = snapshot.currentIndex.takeIf { it in entries.indices }
        val start = (from ?: (snapshot.place.coerceAtLeast(0) - ROWS_BEFORE_THE_PLACE)).coerceIn(0, entries.size)
        val end = (start + count).coerceAtMost(entries.size)
        val states = playStates()
        val at = now()
        val rows = (start until end).map { position -> row(position, entries[position], current, states, at) }
        return ScreenQueuePage(version.get(), entries.size, current, start, rows)
    }

    private fun row(
        position: Int,
        entry: QueueEntry,
        current: Int?,
        states: Map<MediaItemId, PlayState>,
        at: Instant,
    ): ScreenQueueRow {
        val item = entry.item.item
        val face = shield.face(item)
        return ScreenQueueRow(
            key = item.id.value,
            position = position,
            title = face.title,
            facts = mediaItemFacts(item, entry.item.pillar, at),
            length = face.duration?.let(::formatClock),
            thumbnail = face.artworkUrl?.value,
            played = when (states[item.id]) {
                PlayState.Played -> ScreenRowPlayed.PLAYED
                is PlayState.InProgress -> ScreenRowPlayed.PART
                else -> ScreenRowPlayed.UNPLAYED
            },
            current = position == current,
        )
    }

    override fun play(position: Int, key: String): String? {
        val entries = queue.state.value.entries
        val at = position.takeIf { entries.getOrNull(it)?.item?.item?.id?.value == key }
            ?: entries.indexOfFirst { it.item.item.id.value == key }.takeIf { it >= 0 }
        if (at == null) {
            Diag.log(
                TAG,
                "dewidebug the PC screen page asked to play queue row #$position ($key), which is no longer " +
                    "in the queue of ${entries.size}; nothing played, the page is told to fetch the rows again",
            )
            return "that item is no longer in the queue"
        }
        Diag.log(
            TAG,
            "dewidebug the PC screen page asks to play queue row #$position ($key), " +
                (if (at == position) "still at #$at" else "moved to #$at since the page read it") +
                "; played as a tap on that row in the Queue tab (jumpTo), on whatever plays now",
        )
        queue.jumpTo(at)
        return null
    }

    private companion object {
        const val TAG = "screen"
        const val ROWS_BEFORE_THE_PLACE = 5
    }
}
