package com.dewijones92.totum.data.channel

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.domain.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext

public data class CheckedChannel(val channelId: String, val latest: MediaItem?, val checkedAt: Instant)

public interface ChannelLatestStore {
    public fun observe(): Flow<List<CheckedChannel>>

    public suspend fun checkedAt(): Map<String, Instant>

    public suspend fun put(checked: List<CheckedChannel>)
}

public data class ChannelCheckProgress(val checked: Int, val total: Int)

public sealed interface ChannelCheckSummary {
    public data object AlreadyRunning : ChannelCheckSummary

    public data class Done(
        val due: Int,
        val skippedFresh: Int,
        val withUpload: Int,
        val neverUploaded: Int,
        val failed: Int,
        val skippedFailedRecently: Int = 0,
        val decodedChars: Long,
        val elapsedMs: Long,
        val deferred: Int = 0,
        val notAsked: Int = 0,
        val stoppedEarly: String? = null,
    ) : ChannelCheckSummary

    public data class HeldAfterServerErrors(val since: Instant, val until: Instant) : ChannelCheckSummary
}

public data class CheckAges(val neverChecked: Int, val oldest: Duration?)

@Suppress("TooManyFunctions")
public class ChannelLatestUploads(
    private val fetcher: HttpTextFetcher,
    private val store: ChannelLatestStore,
    private val clock: Clock = Clock.systemUTC(),
    private val concurrency: Int = DEFAULT_CONCURRENCY,
    private val maxAge: Duration = DEFAULT_MAX_AGE,
    private val batchSize: Int = DEFAULT_BATCH,
    private val memory: ChannelCheckMemory = InMemoryChannelCheckMemory(),
    private val memoryNow: () -> String = ::jvmHeapNow,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    private val _held = MutableStateFlow<ChannelCheckSummary.HeldAfterServerErrors?>(null)

    public val held: StateFlow<ChannelCheckSummary.HeldAfterServerErrors?> = _held.asStateFlow()

    public val showHeld: Flow<ChannelCheckSummary.HeldAfterServerErrors?> = channelFlow {
        held.collectLatest { hold ->
            val leftMs = hold?.let { Duration.between(clock.instant(), it.until).toMillis() } ?: 0L
            if (hold != null && leftMs > 0) {
                send(hold)
                delay(leftMs)
                Diag.log(TAG, "dewidebug channel check pause lifted at ${hold.until}: the paused line is hidden")
            }
            send(null)
        }
    }

    private val running = Mutex()

    @Volatile
    private var current: Run? = null
    private val failedAt = ConcurrentHashMap<String, Instant>()
    private val answeredServerError: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var serverErrorsAt: Instant? = null

    @Volatile
    private var recalled = false
    private val _progress = MutableStateFlow<ChannelCheckProgress?>(null)

    public val progress: StateFlow<ChannelCheckProgress?> = _progress.asStateFlow()

    public fun latest(): Flow<List<MediaItem>> = store.observe().map { rows -> rows.mapNotNull { it.latest } }

    public suspend fun staleCount(channelIds: List<String>): Int =
        staleOf(channelIds.distinct(), store.checkedAt(), clock.instant()).size

    public suspend fun checkAges(channelIds: List<String>): CheckAges {
        val now = clock.instant()
        val checkedAt = store.checkedAt()
        val ids = channelIds.distinct()
        return CheckAges(
            neverChecked = ids.count { it !in checkedAt },
            oldest = ids.mapNotNull { checkedAt[it] }.minOrNull()?.let { Duration.between(it, now) },
        )
    }

    public suspend fun refresh(
        channelIds: List<String>,
        force: Boolean = false,
        atMost: Int = Int.MAX_VALUE,
    ): ChannelCheckSummary {
        if (!running.tryLock()) {
            Diag.log(TAG, "channel check already running — not starting a second")
            return ChannelCheckSummary.AlreadyRunning
        }
        try {
            return withContext(PoliteGate.background()) {
                recall()
                heldAfterServerErrors(force) ?: check(channelIds.distinct(), force, atMost)
            }
        } finally {
            current = null
            _progress.value = null
            running.unlock()
        }
    }

    public suspend fun awaitRunning(): Unit = running.withLock { }

    public fun stopRunning(why: String) {
        val run = current
        val reached = run?.let { "${it.done.get()} of ${it.due} done" } ?: "none running"
        Diag.log(TAG, "channel check asked to stop ($why): $reached")
        if (run != null && run.stoppedEarly == null) run.stoppedEarly = why
    }

    private suspend fun recall() {
        if (recalled) return
        recalled = true
        val notes = runCatching { withContext(io) { memory.load() } }.getOrElse {
            Diag.warn(TAG, "dewidebug channel check: could not read what earlier runs remembered", it)
            ChannelCheckNotes()
        }
        val now = clock.instant()
        val kept = notes.failedAt.filterValues { within(it, now, KEEP_FAILURES) }
        failedAt.putAll(kept)
        answeredServerError += notes.answeredServerError.intersect(kept.keys)
        serverErrorsAt = notes.serverErrorsAt?.takeIf { within(it, now, FAILED_RETRY) }?.let { wallEndedBy(it, now) }
        Diag.log(
            TAG,
            "dewidebug channel check: remembered from earlier runs (before any restart): " +
                "${kept.size} channel(s) that failed within $KEEP_FAILURES and have not answered since " +
                "(${kept.count { within(it.value, now, FAILED_RETRY) }} of them within $FAILED_RETRY, so skipped; " +
                "${answeredServerError.size} of them answered a server error; " +
                "${notes.failedAt.size - kept.size} older or stamped in the future forgotten), " +
                "last wall of server errors: ${notes.serverErrorsAt ?: "none"}" +
                if (notes.serverErrorsAt != null && serverErrorsAt == null) " (over, or stamped in the future)" else "",
        )
    }

    private suspend fun wallEndedBy(wall: Instant, now: Instant): Instant? {
        val newest = runCatching { store.checkedAt().values.filterNot { it.isAfter(now) }.maxOrNull() }.getOrElse {
            Diag.warn(TAG, "dewidebug channel check: could not read when channels were last checked", it)
            null
        }
        if (newest == null || !newest.isAfter(wall)) return wall
        Diag.log(
            TAG,
            "dewidebug channel check: the remembered wall of server errors at $wall is over, because a channel " +
                "answered a check asked at $newest, after it (that answer's end of the wall was not saved before " +
                "the restart)",
        )
        return null
    }

    private fun heldAfterServerErrors(force: Boolean): ChannelCheckSummary.HeldAfterServerErrors? {
        val since = serverErrorsAt ?: return null
        val until = since.plus(FAILED_RETRY)
        val now = clock.instant()
        if (!within(since, now, FAILED_RETRY)) {
            if (since.isAfter(now)) {
                Diag.log(TAG, "dewidebug the last wall of server errors is stamped $since, after now ($now): expired")
            }
            return null
        }
        if (force) {
            Diag.log(TAG, "channel check asked for by hand (force=true) during the wait after server errors at $since")
            return null
        }
        Diag.log(
            TAG,
            "channel check not started: the channel feeds answered $SERVER_ERRORS_IN_A_ROW server errors in a row " +
                "at $since, so nothing is asked until $until " +
                "(${Duration.between(now, until).toMinutes()} min from now)",
        )
        return ChannelCheckSummary.HeldAfterServerErrors(since, until).also { _held.value = it }
    }

    private suspend fun check(ids: List<String>, force: Boolean, atMost: Int): ChannelCheckSummary.Done {
        _held.value = null
        val now = clock.instant()
        forgetOldFailures(now)
        val checkedAt = if (force) emptyMap() else store.checkedAt()
        val stale = staleOf(ids, checkedAt, now)
        val ready = if (force) {
            stale
        } else {
            stale.filterNot { id -> failedAt[id]?.let { within(it, now, FAILED_RETRY) } == true }
        }
        val knownFailing = answeredServerError.toSet()
        val due = ready.sortedBy { checkedAt[it] ?: Instant.MIN }.take(atMost)
        Diag.log(
            TAG,
            "channel check: ${due.size} due of ${ids.size} (force=$force, fresh within $maxAge skipped, " +
                "${stale.size - ready.size} failed within $FAILED_RETRY skipped, " +
                "${ready.size - due.size} stale ones left for a later run by this run's limit of " +
                "${atMost.takeIf { it < Int.MAX_VALUE } ?: "none"}, the stalest taken first, " +
                "${due.count { it in knownFailing }} that answered a server error before and nothing since, asked " +
                "in their turn with their server errors not counted towards a wall)",
        )
        val run = Run(due.size, now, clock.millis(), knownFailing)
        current = run
        val known = store.observe().first().associate { it.channelId to it.latest }
        _progress.value = ChannelCheckProgress(0, due.size)
        val gate = Semaphore(concurrency)
        val results = try {
            coroutineScope {
                due.map { id ->
                    async {
                        gate.withPermit {
                            val askedAt = run.lock.withLock { clock.instant().takeIf { run.stoppedEarly == null } }
                            val outcome = askedAt?.let { fetch(id, run.bytes, known[id], it) } ?: Outcome.NotAsked
                            run.lock.withLock { settle(run, id, outcome) }
                            _progress.value = ChannelCheckProgress(run.done.incrementAndGet(), due.size)
                            outcome
                        }
                    }
                }.awaitAll()
            }
        } finally {
            withContext(NonCancellable) {
                run.lock.withLock { flush(run) }
                showHoldStillInForce()
            }
        }
        return summarise(run, results, ids.size - stale.size, stale.size - ready.size, ready.size - due.size)
    }

    private fun forgetOldFailures(now: Instant) {
        val old = failedAt.filterValues { !within(it, now, KEEP_FAILURES) }
        if (old.isEmpty()) return
        old.forEach { (id, at) -> failedAt.remove(id, at) }
        answeredServerError -= old.keys
        Diag.log(
            TAG,
            "dewidebug channel check: forgot ${old.size} failure(s) older than $KEEP_FAILURES or stamped after now " +
                "($now); those channels' server errors count towards a wall again",
        )
    }

    private fun showHoldStillInForce() {
        if (_held.value != null) return
        val since = serverErrorsAt ?: return
        if (!within(since, clock.instant(), FAILED_RETRY)) return
        val hold = ChannelCheckSummary.HeldAfterServerErrors(since, since.plus(FAILED_RETRY))
        _held.value = hold
        Diag.log(
            TAG,
            "dewidebug channel check over with the pause after server errors at $since still in force (no answer " +
                "ended it): the paused line is shown again until ${hold.until}",
        )
    }

    private suspend fun settle(run: Run, id: String, outcome: Outcome) {
        when (outcome) {
            is Outcome.Checked -> {
                run.pending += outcome.row
                if (failedAt.remove(id) != null) run.failuresChanged = true
                answeredServerError -= id
                run.serverErrorsInARow = 0
                serverErrorsAt?.takeIf { run.stoppedEarly == null }?.let { wall ->
                    serverErrorsAt = null
                    run.failuresChanged = true
                    Diag.log(
                        TAG,
                        "dewidebug channel check: $id answered, so the wall of server errors at $wall is over"
                    )
                }
            }
            is Outcome.Failed -> {
                run.failures += "$id: ${outcome.detail}"
                failedAt[id] = run.startedAt
                run.failuresChanged = true
                if (outcome.httpStatus in SERVER_ERRORS) noteServerError(run, id, outcome)
            }
            Outcome.NotAsked -> run.notAsked++
        }
        val nowMs = clock.millis()
        if (run.pending.size >= batchSize || run.saveNow || nowMs - run.flushedAtMs >= FLUSH_EVERY_MS) {
            run.saveNow = false
            flush(run)
            run.flushedAtMs = nowMs
        }
        if (nowMs - run.progressAtMs >= PROGRESS_EVERY_MS) {
            run.progressAtMs = nowMs
            Diag.log(TAG, "${run.progressLine(nowMs)}, memory: ${memoryLine()}")
        }
    }

    private suspend fun noteServerError(run: Run, id: String, failed: Outcome.Failed) {
        run.serverErrors++
        answeredServerError += id
        if (id in run.knownFailing) {
            run.serverErrorsFromKnownFailing++
            return
        }
        run.serverErrorsInARow++
        if (run.serverErrorsInARow < SERVER_ERRORS_IN_A_ROW || run.stoppedEarly != null) return
        val at = clock.instant()
        serverErrorsAt = at
        _held.value = ChannelCheckSummary.HeldAfterServerErrors(at, at.plus(FAILED_RETRY))
        run.failuresChanged = true
        run.saveNow = true
        run.stoppedEarly = "the channel feeds answered $SERVER_ERRORS_IN_A_ROW server errors in a row " +
            "(the last: ${failed.detail}); the channels not yet asked are left for a run after ${at.plus(FAILED_RETRY)}"
        Diag.warn(
            TAG,
            "channel check stopping early: ${run.stoppedEarly} [done=${run.done.get()} of ${run.due}, " +
                "serverErrors=${run.serverErrors}, failed=${run.failures.size}, memory: ${memoryLine()}]",
        )
    }

    private suspend fun memoryLine(): String =
        runCatching { withContext(io) { memoryNow() } }.getOrElse { "unreadable ($it)" }

    private suspend fun summarise(
        run: Run,
        results: List<Outcome>,
        skippedFresh: Int,
        skippedFailedRecently: Int,
        deferred: Int,
    ): ChannelCheckSummary.Done {
        val checked = results.filterIsInstance<Outcome.Checked>()
        val summary = ChannelCheckSummary.Done(
            due = run.due,
            skippedFresh = skippedFresh,
            withUpload = checked.count { it.row.latest != null },
            neverUploaded = checked.count { it.row.latest == null },
            failed = run.failures.size,
            skippedFailedRecently = skippedFailedRecently,
            decodedChars = run.bytes.get(),
            elapsedMs = clock.millis() - run.startedAtMs,
            deferred = deferred,
            notAsked = run.notAsked,
            stoppedEarly = run.stoppedEarly,
        )
        Diag.log(
            TAG,
            "channel check done: $summary [server errors from channels that answered one before, not counted towards " +
                "a wall: ${run.serverErrorsFromKnownFailing}; memory: ${memoryLine()}]",
        )
        run.failures.take(FAILURES_LOGGED).forEach { Diag.warn(TAG, "channel check failed $it") }
        return summary
    }

    private fun staleOf(ids: List<String>, checkedAt: Map<String, Instant>, now: Instant): List<String> =
        ids.filter { id -> checkedAt[id]?.let { Duration.between(it, now) >= maxAge } ?: true }

    private suspend fun flush(run: Run) {
        if (run.pending.isNotEmpty()) {
            store.put(run.pending.toList())
            run.saved += run.pending.size
            run.pending.clear()
        }
        if (run.failuresChanged) {
            run.failuresChanged = false
            val now = clock.instant()
            val notes = notesAt(now)
            runCatching { withContext(io) { memory.save(notes) } }
                .onFailure { Diag.warn(TAG, "dewidebug channel check: could not remember its failures", it) }
        }
    }

    private fun notesAt(now: Instant): ChannelCheckNotes {
        val kept = failedAt.filterValues { within(it, now, KEEP_FAILURES) }
        return ChannelCheckNotes(kept, serverErrorsAt, answeredServerError.intersect(kept.keys))
    }

    private suspend fun fetch(channelId: String, bytes: AtomicLong, known: MediaItem?, askedAt: Instant): Outcome =
        when (val fetched = fetcher.fetch(ChannelFeedParser.feedUrlFor(channelId))) {
            is FetchResult.Failure -> Outcome.Failed(fetched.detail, fetched.httpStatus)
            is FetchResult.Success -> {
                bytes.addAndGet(fetched.body.length.toLong())
                val uploads = withContext(Dispatchers.Default) { ChannelFeedParser.uploads(fetched.body) }
                if (uploads == null) {
                    Outcome.Failed("not a channel feed", null)
                } else {
                    val newest = uploads.maxByOrNull { it.publishedAt!! }
                    if (newest == null && known != null) {
                        Diag.log(TAG, "$channelId: its feed listed no uploads; keeping the known \"${known.title}\"")
                    }
                    Outcome.Checked(CheckedChannel(channelId, newest ?: known, askedAt))
                }
            }
        }

    private class Run(val due: Int, val startedAt: Instant, val startedAtMs: Long, val knownFailing: Set<String>) {
        val lock = Mutex()
        val done = AtomicInteger()
        val bytes = AtomicLong()
        val failures = mutableListOf<String>()
        val pending = mutableListOf<CheckedChannel>()
        var failuresChanged = false
        var saveNow = false
        var saved = 0
        var notAsked = 0
        var serverErrors = 0
        var serverErrorsInARow = 0
        var serverErrorsFromKnownFailing = 0
        var flushedAtMs = startedAtMs
        var progressAtMs = startedAtMs

        @Volatile
        var stoppedEarly: String? = null

        fun progressLine(nowMs: Long): String =
            "channel check progress: ${done.get() + 1} of $due done in ${(nowMs - startedAtMs) / MS_PER_S}s " +
                "(failed=${failures.size}, of them server errors=$serverErrors, " +
                "server errors in a row now=$serverErrorsInARow, saved so far=$saved)"
    }

    private sealed interface Outcome {
        data class Checked(val row: CheckedChannel) : Outcome
        data class Failed(val detail: String, val httpStatus: Int?) : Outcome
        data object NotAsked : Outcome
    }

    private companion object {
        const val TAG = "subs"
        const val DEFAULT_CONCURRENCY = 6
        const val DEFAULT_BATCH = 50
        const val FAILURES_LOGGED = 3
        const val SERVER_ERRORS_IN_A_ROW = 10
        const val FLUSH_EVERY_MS = 5_000L
        const val PROGRESS_EVERY_MS = 30_000L
        const val MS_PER_S = 1_000L
        val SERVER_ERRORS = 500..599
        val DEFAULT_MAX_AGE: Duration = Duration.ofHours(6)
        val FAILED_RETRY: Duration = Duration.ofMinutes(30)
        val KEEP_FAILURES: Duration = Duration.ofDays(7)

        fun within(at: Instant, now: Instant, window: Duration): Boolean =
            !at.isAfter(now) && Duration.between(at, now) < window
    }
}

private const val BYTES_PER_MB = 1024L * 1024L

public fun jvmHeapNow(): String {
    val runtime = Runtime.getRuntime()
    return "heapUsed=${(runtime.totalMemory() - runtime.freeMemory()) / BYTES_PER_MB}MB " +
        "heapMax=${runtime.maxMemory() / BYTES_PER_MB}MB"
}

public class InMemoryChannelLatestStore : ChannelLatestStore {
    private val rows = MutableStateFlow<Map<String, CheckedChannel>>(emptyMap())

    override fun observe(): Flow<List<CheckedChannel>> = rows.map { it.values.toList() }

    override suspend fun checkedAt(): Map<String, Instant> = rows.value.mapValues { it.value.checkedAt }

    override suspend fun put(checked: List<CheckedChannel>) {
        rows.value = rows.value + checked.associateBy { it.channelId }
    }
}
