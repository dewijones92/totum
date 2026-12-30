package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.Chosen
import com.dewijones92.totum.playback.PlaybackProgressStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

internal fun randomStartMs(durationMs: Long, random: Random): Long? {
    val endMargin = minOf(END_MARGIN_MS, durationMs / END_MARGIN_FRACTION)
    val latest = durationMs - endMargin
    return if (latest <= 0) null else random.nextLong(0, latest)
}

class RandomStarts(
    private val inner: PlaybackProgressStore,
    private val file: File?,
    private val scope: CoroutineScope,
    private val random: Random = Random.Default,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val startsHere: (MediaItemId) -> Unit = {},
) : PlaybackProgressStore by inner {

    private val pending = ConcurrentHashMap(load())

    fun assign(items: List<MediaItem>, why: String, atRandom: Boolean?) {
        if (atRandom == null) {
            Diag.log("shuffle", "starts for $why: not asked, so ${items.size} item(s) resume as usual")
            return
        }
        if (!atRandom) {
            items.forEach { pending[it.id] = 0L }
            Diag.log("shuffle", "starts from the top for $why: ${items.size} item(s) play from 0:00 once")
            save()
            return
        }
        var withoutDuration = 0
        items.forEach { item ->
            val start = item.duration?.inWholeMilliseconds?.let { randomStartMs(it, random) }
            if (start == null) {
                withoutDuration++
                pending[item.id] = ONCE_LENGTH_KNOWN
            } else {
                pending[item.id] = start
            }
        }
        Diag.log(
            "shuffle",
            "random starts for $why: ${items.size - withoutDuration} of ${items.size} item(s)" +
                if (withoutDuration > 0) {
                    ", $withoutDuration with no known duration pick theirs once the player knows the length"
                } else {
                    ""
                },
        )
        save()
    }

    fun peek(itemId: MediaItemId): Long? = pending[itemId]?.coerceAtLeast(0)

    override suspend fun startOnceLengthKnown(itemId: MediaItemId, durationMs: Long): Long? {
        if (pending[itemId] != ONCE_LENGTH_KNOWN) return null
        val start = randomStartMs(durationMs, random)
        if (start == null) {
            pending[itemId] = 0L
            Diag.log("shuffle", "${itemId.value} is ${durationMs}ms long, too short for a random start; from the top")
        } else {
            pending[itemId] = start
            Diag.log("shuffle", "${itemId.value} is ${durationMs}ms long: its random start is ${start}ms, picked now")
        }
        save()
        return start
    }

    override suspend fun resumePositionMs(itemId: MediaItemId): Long? {
        val start = pending[itemId] ?: return inner.resumePositionMs(itemId)
        startsHere(itemId)
        Diag.log(
            "shuffle",
            when (start) {
                ONCE_LENGTH_KNOWN ->
                    "${itemId.value} starts from the top for now: its random point is picked once its length is known"
                0L -> "${itemId.value} starts from the top: it was shuffled without random starts"
                else ->
                    "${itemId.value} starts at ${start}ms, a random point picked when it was shuffled"
            },
        )
        return start.coerceAtLeast(0)
    }

    override suspend fun lastSavedAtEpochMs(itemId: MediaItemId): Long? =
        if (pending.containsKey(itemId)) null else inner.lastSavedAtEpochMs(itemId)

    override suspend fun save(itemId: MediaItemId, positionMs: Long, durationMs: Long?, chosen: Chosen) {
        pending.remove(itemId)?.let {
            Diag.log("shuffle", "${itemId.value} has played from its shuffle start; it resumes as usual from now on")
            save()
        }
        inner.save(itemId, positionMs, durationMs, chosen)
    }

    override suspend fun setPlayed(itemId: MediaItemId, played: Boolean) {
        if (!played && pending.remove(itemId) != null) {
            Diag.log("shuffle", "dewidebug ${itemId.value} marked unplayed; its pending random start is cleared")
            save()
        }
        inner.setPlayed(itemId, played)
    }

    fun keepOnly(queued: Set<MediaItemId>) {
        val gone = pending.keys - queued
        if (gone.isEmpty()) return
        gone.forEach(pending::remove)
        Diag.log("shuffle", "${gone.size} random start(s) dropped: their items left the queue")
        save()
    }

    fun follow(queue: PlaybackQueue) {
        scope.launch {
            queue.hydrated.first { it }
            queue.state.collect { snapshot -> keepOnly(snapshot.entries.mapTo(mutableSetOf()) { it.item.item.id }) }
        }
    }

    private val writing = Mutex()

    companion object {
        fun saved(
            inner: PlaybackProgressStore,
            context: android.content.Context,
            scope: CoroutineScope,
            startsHere: (MediaItemId) -> Unit,
        ): RandomStarts =
            RandomStarts(inner, File(context.filesDir, "random-starts.txt"), scope, startsHere = startsHere)
    }

    private fun load(): Map<MediaItemId, Long> = runCatching {
        val file = file?.takeIf { it.exists() } ?: return@runCatching emptyMap()
        file.readLines().mapNotNull { line ->
            val (id, ms) = line.split('\t').takeIf { it.size == 2 } ?: return@mapNotNull null
            ms.toLongOrNull()?.let { MediaItemId(id) to it }
        }.toMap()
    }.getOrElse {
        Diag.warn("shuffle", "random starts unreadable, starting afresh: $it")
        emptyMap()
    }

    private fun save() {
        val file = file ?: return
        scope.launch(io) {
            writing.withLock {
                runCatching {
                    file.parentFile?.mkdirs()
                    file.writeText(pending.entries.joinToString("") { (id, ms) -> "${id.value}\t$ms\n" })
                }.onFailure { Diag.warn("shuffle", "random starts not saved: $it") }
            }
        }
    }
}

private const val ONCE_LENGTH_KNOWN = -1L
private const val END_MARGIN_MS = 10_000L
private const val END_MARGIN_FRACTION = 10
