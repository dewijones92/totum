package com.dewijones92.totum.screens

import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.domain.ItemShield
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.withArtworkFrom
import com.dewijones92.totum.playback.cast.ScreenQueue
import com.dewijones92.totum.playback.cast.ScreenQueuePage
import com.dewijones92.totum.playback.cast.ScreenQueueRow
import com.dewijones92.totum.playback.cast.ScreenRowPlayed
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.playCurrentOrNext
import com.dewijones92.totum.ui.common.lengthChipText
import com.dewijones92.totum.ui.common.liveNowIn
import com.dewijones92.totum.ui.common.mediaItemFacts
import com.dewijones92.totum.ui.common.withLearnedLength
import com.dewijones92.totum.video.LiveState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration

class ScreenRowSources(
    val playStates: StateFlow<Map<MediaItemId, PlayState>>,
    val shieldChanges: Flow<Any?> = emptyFlow(),
    val learnedLengths: StateFlow<Map<String, Duration>> = MutableStateFlow(emptyMap()),
    val live: StateFlow<Map<String, LiveState>> = MutableStateFlow(emptyMap()),
    val sourceArtwork: StateFlow<Map<SourceId, HttpUrl>> = MutableStateFlow(emptyMap()),
)

class PhoneScreenQueue(
    private val queue: PlaybackQueue,
    private val sources: ScreenRowSources,
    private val scope: CoroutineScope,
    private val shield: ItemShield = ItemShields,
    private val now: () -> Instant = Instant::now,
    private val work: CoroutineDispatcher = Dispatchers.Default,
    private val choosesNext: () -> Boolean = { false },
) : ScreenQueue {
    private val version = AtomicLong()
    private val startLock = Any()
    private var starting: Start? = null

    init {
        scope.launch { queue.state.collect { version.incrementAndGet() } }
        moveTheVersionOn(sources.playStates.map { states -> states.mapValues { playedOf(it.value) } })
        moveTheVersionOn(sources.shieldChanges)
        moveTheVersionOn(sources.learnedLengths)
        moveTheVersionOn(sources.live.map { states -> states.mapValues { it.value.phase } })
        moveTheVersionOn(sources.sourceArtwork)
    }

    private fun moveTheVersionOn(changes: Flow<Any?>) {
        scope.launch { changes.distinctUntilChanged().drop(1).flowOn(work).collect { version.incrementAndGet() } }
    }

    override fun version(): Long = version.get()

    override fun nextIsComing(): Boolean = queue.findsAnother || choosesNext()

    override fun page(from: Int?, count: Int): ScreenQueuePage {
        val versionBeforeTheRows = version.get()
        val snapshot = queue.state.value
        val entries = snapshot.entries
        val current = snapshot.currentIndex.takeIf { it in entries.indices }
        val start = (from ?: (snapshot.place.coerceAtLeast(0) - ROWS_BEFORE_THE_PLACE)).coerceIn(0, entries.size)
        val end = (start + count).coerceAtMost(entries.size)
        val looks = Looks(
            sources.playStates.value,
            sources.learnedLengths.value,
            sources.live.value,
            sources.sourceArtwork.value,
        )
        val at = now()
        val rows = (start until end).map { position -> row(position, entries[position], current, looks, at) }
        return ScreenQueuePage(versionBeforeTheRows, entries.size, current, start, rows)
    }

    private class Start(val job: Job, val askedAtMs: Long)

    private class Looks(
        val states: Map<MediaItemId, PlayState>,
        val learned: Map<String, Duration>,
        val live: Map<String, LiveState>,
        val artwork: Map<SourceId, HttpUrl>,
    )

    private fun row(position: Int, entry: QueueEntry, current: Int?, looks: Looks, at: Instant): ScreenQueueRow {
        val item = entry.item.item
        val face = shield.face(item)
        return ScreenQueueRow(
            key = item.id.value,
            position = position,
            title = face.title,
            facts = mediaItemFacts(item, entry.item.pillar, at),
            length = lengthChipText(
                face.withLearnedLength(looks.learned[item.id.value]),
                live = liveNowIn(looks.live, item.id, item.contentKind),
            ),
            thumbnail = item.withArtworkFrom(looks.artwork).thumbnailUrl?.value,
            played = playedOf(looks.states[item.id]),
            current = position == current,
            blurred = face.blurThumbnail,
        )
    }

    private fun playedOf(state: PlayState?): ScreenRowPlayed = when (state) {
        PlayState.Played -> ScreenRowPlayed.PLAYED
        is PlayState.InProgress -> ScreenRowPlayed.PART
        else -> ScreenRowPlayed.UNPLAYED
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
                "; played as a tap on that row in the Queue tab is (jumpTo by its item, checked again at the " +
                "jump), on whatever plays now",
        )
        queue.jumpTo(at, expected = MediaItemId(key))
        return null
    }

    override fun startCurrent(): String? {
        if (queue.state.value.entries.isEmpty()) {
            Diag.log(
                TAG,
                "dewidebug play from the PC screen page with nothing loaded: the queue is empty, nothing played"
            )
            return "the queue on the ${DeviceWord.word} is empty"
        }
        synchronized(startLock) {
            val askedAtMs = now().toEpochMilli()
            val runningForMs = starting?.takeIf { it.job.isActive }?.let { askedAtMs - it.askedAtMs }
            if (runningForMs != null) {
                val ignored = runningForMs in 0L until REPEAT_IGNORED_FOR_MS
                val outcome = if (ignored) {
                    "is ignored rather than starting the queue a second time"
                } else {
                    "starts the queue again: a start holds back others for $REPEAT_IGNORED_FOR_MS ms only"
                }
                Diag.log(
                    TAG,
                    "dewidebug play from the PC screen page with nothing loaded, again: the start asked " +
                        "$runningForMs ms ago is still in flight (its item is still loading), so this one $outcome",
                )
                if (ignored) return null
            }
            val job = scope.launch {
                queue.playCurrentOrNext("the PC screen page's play, with nothing loaded on the phone")
            }
            starting = Start(job, askedAtMs)
        }
        return null
    }

    private companion object {
        const val TAG = "screen"
        const val ROWS_BEFORE_THE_PLACE = 5
        const val REPEAT_IGNORED_FOR_MS = 25_000L
    }
}
