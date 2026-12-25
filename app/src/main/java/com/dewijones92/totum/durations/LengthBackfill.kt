package com.dewijones92.totum.durations

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.wantsALength
import com.dewijones92.totum.domain.withLength
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration

data class BackfillLimits(
    val inFlight: Int = IN_FLIGHT,
    val settleMs: Long = SETTLE_MS,
    val windowMs: Long = WINDOW_MS,
    val unmeteredAsks: Int = UNMETERED_ASKS,
    val meteredAsks: Int = METERED_ASKS,
)

class LengthBackfill(
    val lengths: VideoLengths,
    private val free: suspend (MediaItem) -> Duration?,
    private val unmetered: () -> Boolean,
    private val onLearned: suspend (MediaItem) -> Unit,
    private val scope: CoroutineScope,
    private val limits: BackfillLimits = BackfillLimits(),
    private val now: () -> Long = System::currentTimeMillis,
    private val gate: CoroutineContext = PoliteGate.background(),
    private val io: CoroutineContext = Dispatchers.IO,
) {
    private class Found(val length: Duration, val via: String)

    private val _known = MutableStateFlow<Map<String, Duration>>(emptyMap())

    val known: StateFlow<Map<String, Duration>> = _known.asStateFlow()

    private val pending = LinkedHashMap<String, MediaItem>()
    private val inFlight = HashSet<String>()
    private val finding = HashMap<String, CompletableDeferred<Found?>>()
    private val shown = HashSet<String>()
    private val filledVia = LinkedHashMap<String, Int>()
    private val window = AskWindow(limits, unmetered, now)
    private var working = false
    private var setAside = 0

    fun rowShown(item: MediaItem) {
        if (!item.wantsALength) return
        val id = item.id.value
        synchronized(this) {
            shown += id
            if (_known.value.containsKey(id) || id in inFlight || pending.containsKey(id)) return
            pending[id] = item
            if (working) return
            working = true
        }
        scope.launch(io) { drain() }
    }

    fun rowGone(id: String) {
        synchronized(this) { pending.remove(id) }
    }

    suspend fun lengthOf(item: MediaItem): Duration? = find(item)?.also { record(item.id.value, it) }?.length

    suspend fun learn(item: MediaItem, length: Duration, via: String) {
        val id = item.id.value
        if (!length.isPositive() || _known.value[id] == length) return
        lengths.keep(mapOf(id to length))
        record(id, Found(length, via))
        Diag.log(TAG, "dewidebug durations: $id learned ${length.inWholeSeconds}s from $via; row had ${item.duration}")
        if (item.duration == null) writeBack(item.withLength(length))
    }

    private suspend fun drain() {
        delay(limits.settleMs)
        val askedBefore = window.asked()
        while (true) {
            val batch = nextBatch() ?: break
            coroutineScope { batch.map { item -> async { resolveRow(item) } }.awaitAll() }
        }
        summarise(asked = window.asked() - askedBefore)
    }

    private fun nextBatch(): List<MediaItem>? = synchronized(this) {
        if (pending.isEmpty()) {
            working = false
            return null
        }
        val room = window.room()
        if (room <= 0) {
            window.logOver(pending.size)
            working = false
            return null
        }
        val ids = pending.keys.toList().takeLast(minOf(limits.inFlight, room))
        ids.map { id -> pending.remove(id)!!.also { inFlight += id } }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun resolveRow(item: MediaItem) {
        val id = item.id.value
        try {
            val found = find(item) ?: return
            record(id, found)
            writeBack(item.withLength(found.length))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Diag.warn(TAG, "dewidebug durations: $id could not be filled", failure)
        } finally {
            synchronized(this) { inFlight -= id }
        }
    }

    private suspend fun find(item: MediaItem): Found? {
        val id = item.id.value
        val (flight, mine) = synchronized(this) {
            val running = finding[id]
            if (running != null) {
                running to false
            } else {
                CompletableDeferred<Found?>().also { finding[id] = it } to true
            }
        }
        if (!mine) {
            Diag.log(TAG, "dewidebug durations: $id is already being looked up; this caller waits for that answer")
            return flight.await()
        }
        var answer: Found? = null
        try {
            answer = search(item)
            return answer
        } finally {
            synchronized(this) { finding -= id }
            flight.complete(answer)
        }
    }

    private suspend fun search(item: MediaItem): Found? {
        val id = item.id.value
        lengths.cached(id)?.let { return Found(it, "the kept lengths") }
        val stored = free(item)?.takeIf { it.isPositive() }
        if (stored != null) {
            lengths.keep(mapOf(id to stored))
            return Found(stored, "an earlier look-up")
        }
        return when (val looked = withContext(gate) { lengths.lookUp(item) }) {
            is VideoLengths.Looked.Known -> {
                if (looked.asked) window.spend()
                Found(looked.length, if (looked.asked) "YouTube" else "the kept lengths")
            }
            is VideoLengths.Looked.NotNow -> {
                if (looked.asked) window.spend() else synchronized(this) { setAside++ }
                null
            }
        }
    }

    private suspend fun writeBack(filled: MediaItem) {
        try {
            onLearned(filled)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
            Diag.warn(TAG, "dewidebug durations: ${filled.id.value} learned its length but could not store it", failure)
        }
    }

    private fun record(id: String, found: Found) {
        _known.update { it + (id to found.length) }
        synchronized(this) { filledVia.merge(found.via, 1, Int::plus) }
    }

    private fun summarise(asked: Int) {
        val line = synchronized(this) {
            val unknown = shown.count { !_known.value.containsKey(it) }
            "$unknown of ${shown.size} rows shown since launch still unknown; " +
                "filled ${filledVia.values.sum()} via $filledVia; " +
                "asked YouTube $asked this run, ${window.asked()} in the window (cap ${window.cap()}); " +
                "${pending.size} waiting, $setAside answers held back (live, no length or an earlier failure)"
        }
        Diag.log(TAG, "dewidebug durations: $line")
        Vitals.set("durations.summary", line)
    }

    private companion object {
        const val TAG = "durations"
    }
}

internal class AskWindow(
    private val limits: BackfillLimits,
    private val unmetered: () -> Boolean,
    private val now: () -> Long,
) {
    private var startedAt = 0L
    private var asked = 0
    private var loggedAt: Long? = null

    @Synchronized
    fun asked(): Int = asked

    @Synchronized
    fun spend() {
        asked++
    }

    @Synchronized
    fun cap(): Int = if (unmetered()) limits.unmeteredAsks else limits.meteredAsks

    @Synchronized
    fun room(): Int {
        val at = now()
        if (at - startedAt >= limits.windowMs) {
            startedAt = at
            asked = 0
        }
        return cap() - asked
    }

    @Synchronized
    fun logOver(waiting: Int) {
        val at = now()
        if (loggedAt?.let { at - it < limits.windowMs } == true) return
        loggedAt = at
        Diag.log(
            "durations",
            "dewidebug durations: not asking for $waiting more row length(s): $asked asked in this " +
                "${limits.windowMs / MINUTE_MS}-minute window, the cap is ${cap()} " +
                "(${if (unmetered()) "Wi-Fi" else "mobile data"}); they wait for the next window",
        )
    }
}

private const val IN_FLIGHT = 4
private const val SETTLE_MS = 400L
private const val MINUTE_MS = 60_000L
private const val WINDOW_MS = 10 * MINUTE_MS
private const val UNMETERED_ASKS = 60
private const val METERED_ASKS = 10
