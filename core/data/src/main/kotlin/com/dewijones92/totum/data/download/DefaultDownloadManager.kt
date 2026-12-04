package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.cause
import com.dewijones92.totum.domain.isPaused
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Routes every download through one [strategy] and records progress in the
 * [store]. Both pillars share this: a podcast enclosure and a video are both just a
 * [PlayableItem], and the handle says which mechanics apply.
 */
// The count is DownloadManager's own interface surface plus three small helpers; splitting it would
// scatter the one thing this class knows, which is how a download is started, stopped and recorded.
@Suppress("TooManyFunctions")
public class DefaultDownloadManager(
    private val downloadDir: File,
    private val store: DownloadStore,
    private val strategy: DownloadStrategy,
    private val scope: CoroutineScope,
    private val onDownloaded: suspend (PlayableItem) -> Unit = {},
    private val nowMs: () -> Long = { System.nanoTime() / NANOS_PER_MS },
    private val mayDelete: suspend (MediaItemId, File) -> Boolean = { _, _ -> true },
    private val heightOf: suspend (File) -> Int? = { null },
    private val connectivity: Connectivity = Connectivity.ALWAYS_ONLINE,
    private val automaticMayUse: (Signal) -> Boolean = { true },
    private val clockMs: () -> Long = System::currentTimeMillis,
) : DownloadManager {

    private val slots = Semaphore(MAX_AT_ONCE)

    private val notes = DownloadNotes(File(downloadDir, NOTES_FILE))

    private val policy = RetryPolicy()

    private val phases = MutableStateFlow<Map<MediaItemId, DownloadPhase>>(emptyMap())

    private val plans = MutableStateFlow<Map<MediaItemId, RetryPlan>>(emptyMap())

    private val waitingForSlot = LinkedHashMap<MediaItemId, Long>()

    private val markedAutomatic: MutableSet<MediaItemId> = ConcurrentHashMap.newKeySet()

    override fun retryPlans(): Flow<Map<MediaItemId, RetryPlan>> = plans.asStateFlow()

    override fun markAutomatic(id: MediaItemId) {
        markedAutomatic += id
    }

    override suspend fun learnFacts(resolved: MediaItem): Unit = store.learnFacts(resolved)

    // Replay nothing and never suspend the producer: a download must not be held up by
    // whether anyone is listening to notifications.
    private val _events = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = EVENT_BUFFER)

    override fun events(): Flow<DownloadEvent> = _events.asSharedFlow()

    private sealed interface Attempt {
        data object Finished : Attempt

        data class Failed(val failure: DownloadState.Failed, val bytesKept: Long, val totalBytes: Long?) : Attempt
    }

    private suspend fun fetchIn(
        item: PlayableItem,
        media: MediaItem,
        target: File,
        audioOnly: Boolean,
        maxHeight: Int?,
    ): Attempt {
        var lastProgressAt = Long.MIN_VALUE
        var heldBack = 0
        var bytesKept = 0L
        var totalBytes: Long? = null
        var retryable: DownloadState.Failed? = null
        strategy.download(item, target, audioOnly, maxHeight).flowOn(PoliteGate.background()).collect { emitted ->
            val state = emitted.measured(media)
            if (state is DownloadState.Downloading) {
                bytesKept = maxOf(bytesKept, state.downloadedBytes)
                totalBytes = state.totalBytes ?: totalBytes
                if (state.downloadedBytes > 0) clearPhase(media.id)
                val now = nowMs()
                if (lastProgressAt != Long.MIN_VALUE && now - lastProgressAt < PROGRESS_WRITE_EVERY_MS) {
                    heldBack++
                    return@collect
                }
                lastProgressAt = now
            } else if (heldBack > 0) {
                Diag.log("download", "${media.title}: $heldBack progress tick(s) not written, at most one a second")
            }
            val recorded = settledUpgrade(media, state)
            if (state is DownloadState.Failed && recorded.first is DownloadState.Failed) {
                retryable = state
                return@collect
            }
            store.put(item, recorded.first, recorded.second ?: audioOnly)
            val passesThrough = state is DownloadState.Failed || state is DownloadState.Downloading
            val told = if (passesThrough) state else recorded.first
            _events.tryEmit(DownloadEvent(media, told))
            reportOutcome(item, media, target, state)
        }
        return retryable?.let { Attempt.Failed(it, bytesKept, totalBytes) } ?: Attempt.Finished
    }

    private suspend fun reportOutcome(item: PlayableItem, media: MediaItem, target: File, state: DownloadState) {
        when (state) {
            is DownloadState.Failed -> {
                Diag.warn("download", "failed ${media.title}: ${state.reason}")
                Diag.log(
                    "download",
                    "${media.title}: the upgrade failed; the copy on the phone stays " +
                        "and it is not retried by itself",
                )
            }
            is DownloadState.Downloaded -> {
                // Whatever produced the finished file, no part-fetched copy of it may
                // survive: the next fetch of this id would resume from bytes belonging to
                // a download that has already finished.
                target.partialDownload().delete()
                target.engineWorkDir().deleteRecursively()
                notes.settled(media.id)
                Diag.log("download", "done ${media.title} sponsorSegmentsCut=${state.sponsorSegmentsCut}")
                onDownloaded(item)
            }
            else -> Unit
        }
    }

    private suspend fun DownloadState.measured(media: MediaItem): DownloadState {
        if (this !is DownloadState.Downloaded || audioOnly || height != null) return this
        val file = File(localPath)
        val found = runCatching { heightOf(file) }
            .onFailure {
                if (it is CancellationException) throw it
                Diag.warn("download", "dewidebug ${media.id.value} height probe failed", it)
            }
            .getOrNull()
        Diag.log(
            "download",
            "dewidebug ${media.id.value} video copy measured: ${found?.let { "${it}p" } ?: "height not readable"} " +
                "[file=${file.name} bytes=${file.length()} audioOnly=$audioOnly]",
        )
        return found?.takeIf { it > 0 }?.let { copy(height = it) } ?: this
    }

    override fun observeDownloads(): Flow<Map<MediaItemId, DownloadState>> =
        combine(store.observeAll(), phases) { states, phase ->
            if (phase.isEmpty()) states else states.mapValues { (id, state) -> state.withPhase(phase[id]) }
        }

    override fun observeDownloaded(): Flow<List<DownloadedMedia>> = store.observeDownloaded()

    override fun observeRecords(): Flow<List<DownloadRecord>> =
        combine(store.observeRecords(), phases) { rows, phase ->
            if (phase.isEmpty()) rows else rows.map { it.copy(state = it.state.withPhase(phase[it.item.item.id])) }
        }

    override fun observe(id: MediaItemId): Flow<DownloadState> =
        observeDownloads().map { it[id] ?: DownloadState.NotDownloaded }.distinctUntilChanged()

    private fun DownloadState.withPhase(phase: DownloadPhase?): DownloadState =
        if (this is DownloadState.Downloading && phase != null) copy(phase = phase) else this

    private fun setPhase(id: MediaItemId, phase: DownloadPhase) = phases.update { it + (id to phase) }

    private fun clearPhase(id: MediaItemId) {
        if (id in phases.value) phases.update { it - id }
    }

    /**
     * The coroutine fetching each item, so it can be stopped.
     *
     * Nothing held them before, which meant more than "no cancel button": [delete] on a download in
     * flight removed the record while the coroutine carried on and wrote it straight back, so the
     * row reappeared and the bytes kept coming. Guarded by a mutex because starts, cancels and
     * completions all touch this and they arrive from different coroutines.
     */
    private val running = mutableMapOf<MediaItemId, Job>()

    private data class Kept(val copy: DownloadState.Downloaded, val audioOnly: Boolean) {
        val word: String get() = if (audioOnly) "sound" else "full"
    }

    private val upgrading = ConcurrentHashMap<MediaItemId, Kept>()
    private val runningLock = Mutex()

    private val recovery = Mutex()

    private val stopping = mutableSetOf<MediaItemId>()

    init {
        // A "Downloading" record at startup means the process died mid-download. Its coroutine is
        // gone, so nothing will ever move it -- but DELETING it, which is what happened until
        // 2026-08-31, makes the download silently un-happen: the row disappears, the partial file
        // becomes bytes nothing points at, and whoever asked for it is told nothing. For a
        // backgrounded app that is often, because Android reclaims the process. Started again instead
        // (ADR 80), or recorded as failed when it may not be, so Library offers Retry. No event is
        // emitted: the row is the surface for this, and a failure notification for something about
        // to be retried automatically would only alarm.
        scope.launch {
            downloadDir
                .listFiles { file -> file.name.endsWith(UPGRADE_SUFFIX) || file.name.endsWith("$UPGRADE_SUFFIX.part") }
                ?.forEach { half ->
                    Diag.warn(
                        "download",
                        "an upgrade the app died during left ${half.name}; cleared, the old copy is kept"
                    )
                    half.delete()
                }
            downloadDir.listFiles { file -> file.name.endsWith(INCOMING_SUFFIX) }?.forEach { half ->
                Diag.warn("download", "a file being sent in when the process stopped left ${half.name}; cleared")
                half.delete()
            }
            recoverStranded()
        }
    }

    override suspend fun recoverStranded(): StrandedDownloads = recovery.withLock {
        val restarted = mutableListOf<MediaItemId>()
        val failed = mutableListOf<MediaItemId>()
        val dropped = mutableListOf<MediaItemId>()
        store.observeAll().first()
            .filterValues { it is DownloadState.Downloading }
            .keys.forEach { id ->
                if (!isStranded(id)) return@forEach
                val request = store.request(id)
                if (request == null) {
                    Diag.warn("download", "dropping interrupted download ${id.value}: no record of what it was")
                    store.remove(id)
                    dropped += id
                } else if (resumeOrFail(request)) {
                    restarted += id
                } else {
                    failed += id
                }
            }
        StrandedDownloads(restarted, failed, dropped)
    }

    private suspend fun isStranded(id: MediaItemId): Boolean = runningLock.withLock {
        id !in stopping && !running.containsKey(id) && store.get(id) is DownloadState.Downloading
    }

    private suspend fun takeRunning(id: MediaItemId): Job? = runningLock.withLock {
        running.remove(id).also { stopping += id }
    }

    private suspend fun doneStopping(id: MediaItemId) {
        withContext(NonCancellable) { runningLock.withLock { stopping -= id } }
    }

    private suspend fun resumeOrFail(request: DownloadRequest): Boolean {
        val id = request.item.item.id
        val title = request.item.item.title
        val attempt = notes.resumedOnceMore(id)
        if (attempt > MAX_RESUMES) {
            Diag.warn(
                "download",
                "\"$title\" was interrupted by the app stopping again (fresh start $attempt); left for Retry",
            )
            store.put(request.item, DownloadState.Failed(INTERRUPTED), request.audioOnly)
            return false
        }
        val height = notes.height(id)
        Diag.log(
            "download",
            "\"$title\" was interrupted by the app stopping; starting it again (fresh start $attempt of " +
                "$MAX_RESUMES) audioOnly=${request.audioOnly} maxHeight=${height ?: "best"}",
        )
        store.remove(id)
        if (notes.wasAutomatic(id)) markedAutomatic += id
        download(request.item, request.audioOnly, height)
        return true
    }

    override suspend fun download(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?) {
        val media = item.item
        val held = store.get(media.id)
        if (held.satisfies(audioOnly)) {
            val where = if (held is DownloadState.Downloading) "already being downloaded" else "already on the phone"
            Diag.log("download", "\"${media.title}\": $where as asked (audioOnly=$audioOnly); not fetched again")
            markedAutomatic -= media.id
            return
        }
        // What is already being fetched is answered from MEMORY, under the lock, never from the
        // store. The store is Room: its first Downloading row lands milliseconds after it is
        // written, so two callers arriving inside that window both read NotDownloaded, both claim
        // the item, and two coroutines then write the same file — a corrupt download for twice the
        // data. Seen on a device 2026-08-31, three queued videos producing six downloads, within a
        // minute of the queue first fetching several at once. Anything that asks twice in quick
        // succession does it: two queue edits, or several URLs shared into the app one after
        // another.
        runningLock.withLock {
            if (running.containsKey(media.id)) {
                Diag.log("download", "already fetching \"${media.title}\" — not starting a second")
                markedAutomatic -= media.id
                return
            }
            notes.asked(media.id, maxHeight)
            val origin = if (markedAutomatic.remove(media.id)) DownloadOrigin.AUTOMATIC else DownloadOrigin.HAND
            notes.origin(media.id, origin == DownloadOrigin.AUTOMATIC)
            running[media.id] = fetch(item, audioOnly, maxHeight, origin)
        }
    }

    /** Starts the coroutine that fetches [item] and records it. Called only while holding the lock. */
    private suspend fun fetch(
        item: PlayableItem,
        audioOnly: Boolean,
        maxHeight: Int? = null,
        origin: DownloadOrigin = DownloadOrigin.HAND,
    ): Job {
        val media = item.item
        val kept = (store.get(media.id) as? DownloadState.Downloaded)?.let { copy ->
            Kept(copy, store.request(media.id)?.audioOnly ?: copy.audioOnly)
        }
        kept?.let { upgrading[media.id] = it } ?: upgrading.remove(media.id)
        if (kept == null) store.put(item, DownloadState.Downloading(0, null), audioOnly)
        _events.tryEmit(DownloadEvent(media, DownloadState.Downloading(0, null)))
        val name = if (kept != null) media.id.upgradeFileName() else media.id.fileName()
        val target = File(downloadDir.apply { mkdirs() }, name)
        Diag.log(
            "download",
            "start audioOnly=$audioOnly maxHeight=${maxHeight ?: "best"} ${media.title}" +
                (kept?.let { " (replacing the ${it.word} copy, kept until this lands)" } ?: ""),
        )
        setPhase(media.id, DownloadPhase.LookingUp(clockMs()))
        val job = scope.launch {
            try {
                carryOn(item, media, target, audioOnly, maxHeight, origin)
            } finally {
                withContext(NonCancellable) {
                    dequeue(media.id)
                    clearPhase(media.id)
                    if (media.id in plans.value) plans.update { it - media.id }
                }
            }
        }
        // Releasing its own claim on the way out, so the map tracks what is ACTUALLY running rather
        // than everything ever started — otherwise "cancel" would cancel an already-completed job,
        // a second request for the item could never start, and the map would grow for the life of
        // the process.
        job.invokeOnCompletion {
            scope.launch { runningLock.withLock { running.remove(media.id) } }
        }
        return job
    }

    @Suppress("LongParameterList")
    private suspend fun carryOn(
        item: PlayableItem,
        media: MediaItem,
        target: File,
        audioOnly: Boolean,
        maxHeight: Int?,
        origin: DownloadOrigin,
    ) {
        val tally = AttemptTally()
        var kept = 0L
        var first = true
        while (true) {
            if (!first || origin == DownloadOrigin.AUTOMATIC) awaitUsable(media, origin, kept)
            first = false
            val attempt = withSlot(media) { fetchIn(item, media, target, audioOnly, maxHeight) }
            val failed = attempt as? Attempt.Failed ?: return landed(media, tally)
            kept = failed.bytesKept
            when (val next = policy.decide(failed.failure, connectivity.now().online, tally)) {
                is RetryDecision.PauseForSignal -> pausedForSignal(media, failed, tally, next)
                is RetryDecision.WaitThenRetry -> waitThenRetry(media, failed, tally, next)
                is RetryDecision.GiveUp -> return giveUp(item, media, audioOnly, failed, tally, next)
            }
        }
    }

    private fun landed(media: MediaItem, tally: AttemptTally) {
        if (tally.withNetwork + tally.other + tally.pausedForSignal > 0) {
            Diag.log(
                "download",
                "dewidebug \"${media.title}\" landed after ${describe(tally)}",
            )
        }
    }

    private fun describe(tally: AttemptTally): String =
        "${tally.withNetwork} network-trouble retries and ${tally.other} other retries made with a connection, " +
            "${tally.pausedForSignal} pauses with no signal (those do not count)"

    private fun announce(media: MediaItem, kept: Long, total: Long?, phase: DownloadPhase) {
        _events.tryEmit(
            DownloadEvent(media, DownloadState.Downloading(kept, total?.takeIf { it >= kept }, phase)),
        )
    }

    private fun pausedForSignal(
        media: MediaItem,
        failed: Attempt.Failed,
        tally: AttemptTally,
        next: RetryDecision.PauseForSignal,
    ) {
        Diag.log(
            "download",
            "dewidebug \"${media.title}\" paused, not failed: there is no usable connection " +
                "(pause ${next.pauses}; cause=${failed.failure.cause}; holding ${failed.bytesKept}B of " +
                "${failed.totalBytes ?: "an unknown total"}; ${describe(tally)}; " +
                "reason ${failed.failure.reason.take(REASON_CHARS)})",
        )
        val phase = DownloadPhase.WaitingForSignal(clockMs(), failed.bytesKept)
        setPhase(media.id, phase)
        announce(media, failed.bytesKept, failed.totalBytes, phase)
    }

    private suspend fun waitThenRetry(
        media: MediaItem,
        failed: Attempt.Failed,
        tally: AttemptTally,
        next: RetryDecision.WaitThenRetry,
    ) {
        val atMs = clockMs() + next.delayMs
        Diag.log(
            "download",
            "dewidebug \"${media.title}\" will retry in ${next.delayMs / MS_PER_S}s " +
                "(try ${next.attempt} of ${next.of} before the long wait; cause=${failed.failure.cause}; " +
                "holding ${failed.bytesKept}B of ${failed.totalBytes ?: "an unknown total"}; ${describe(tally)}; " +
                "reason ${failed.failure.reason.take(REASON_CHARS)})",
        )
        val phase = DownloadPhase.RetryingIn(next.attempt, atMs, failed.bytesKept, failed.failure.reason)
        setPhase(media.id, phase)
        plans.update { it + (media.id to RetryPlan(next.attempt, next.of, atMs)) }
        announce(media, failed.bytesKept, failed.totalBytes, phase)
        delay(next.delayMs)
        plans.update { it - media.id }
    }

    @Suppress("LongParameterList")
    private suspend fun giveUp(
        item: PlayableItem,
        media: MediaItem,
        audioOnly: Boolean,
        failed: Attempt.Failed,
        tally: AttemptTally,
        next: RetryDecision.GiveUp,
    ) {
        Diag.warn(
            "download",
            "dewidebug \"${media.title}\" failed for good: ${next.why} (cause=${failed.failure.cause}; " +
                "holding ${failed.bytesKept}B; ${describe(tally)}; reason ${failed.failure.reason.take(REASON_CHARS)})",
        )
        if (failed.failure.cause in CAUSES_THAT_KEEP_NOTHING) {
            File(downloadDir, media.id.fileName()).let {
                it.partialDownload().delete()
                it.engineWorkDir().deleteRecursively()
            }
        }
        store.put(item, failed.failure, audioOnly)
        _events.tryEmit(DownloadEvent(media, failed.failure))
    }

    private suspend fun <T> withSlot(media: MediaItem, block: suspend () -> T): T {
        val queued = slots.availablePermits == 0
        if (queued) {
            val ahead = enqueue(media.id)
            Diag.log(
                "download",
                "waiting for a free slot: ${media.title} ($ahead ahead of it; at most $MAX_AT_ONCE at once)",
            )
        }
        try {
            return slots.withPermit {
                dequeue(media.id)
                setPhase(media.id, DownloadPhase.LookingUp(clockMs()))
                block()
            }
        } finally {
            dequeue(media.id)
        }
    }

    private fun enqueue(id: MediaItemId): Int = synchronized(waitingForSlot) {
        waitingForSlot[id] = clockMs()
        publishQueue()
        waitingForSlot.size - 1
    }

    private fun dequeue(id: MediaItemId) = synchronized(waitingForSlot) {
        if (waitingForSlot.remove(id) != null) publishQueue()
    }

    private fun publishQueue() {
        val queue = waitingForSlot.entries.withIndex().associate { (index, entry) ->
            entry.key to DownloadPhase.WaitingForSlot(index, entry.value)
        }
        phases.update { current -> current.filterValues { it !is DownloadPhase.WaitingForSlot } + queue }
    }

    private suspend fun awaitUsable(media: MediaItem, origin: DownloadOrigin, kept: Long) {
        val since = clockMs()
        var announced: DownloadPhase? = null
        while (true) {
            val signal = connectivity.now()
            val phase = when {
                !signal.online -> DownloadPhase.WaitingForSignal(since, kept)
                origin == DownloadOrigin.AUTOMATIC && !automaticMayUse(signal) ->
                    DownloadPhase.WaitingForWifi(since, kept)
                else -> break
            }
            if (phase != announced) {
                announced = phase
                setPhase(media.id, phase)
                val waitingFor = if (phase is DownloadPhase.WaitingForWifi) {
                    "Wi-Fi (automatic download, Wi-Fi only is on)"
                } else {
                    "signal"
                }
                Diag.log(
                    "download",
                    "dewidebug \"${media.title}\" is waiting for $waitingFor" +
                        " [online=${signal.online} metered=${signal.metered} origin=$origin holding ${kept}B]",
                )
            }
            withTimeoutOrNull(RECHECK_MS) { connectivity.changes().firstOrNull { it != signal } ?: awaitCancellation() }
        }
        if (announced != null) {
            Diag.log(
                "download",
                "dewidebug \"${media.title}\" can go on: a usable connection is back after " +
                    "${(clockMs() - since) / MS_PER_S}s, " +
                    "resuming from ${kept}B",
            )
            delay(RESUME_SETTLE_MS)
        }
    }

    private fun settledUpgrade(media: MediaItem, state: DownloadState): Pair<DownloadState, Boolean?> {
        val kept = upgrading[media.id] ?: return state to null
        return when (state) {
            is DownloadState.Downloaded -> {
                upgrading.remove(media.id)
                val final = File(downloadDir, media.id.fileName())
                val fetched = File(state.localPath)
                when {
                    fetched.path == final.path -> state to null
                    !fetched.exists() -> state.also {
                        Diag.warn(
                            "download",
                            "${media.title}: finished, but ${fetched.name} is not on the disk; left as reported",
                        )
                    } to null
                    else -> {
                        final.delete()
                        if (!fetched.renameTo(final)) fetched.copyTo(final, overwrite = true).also { fetched.delete() }
                        Diag.log("download", "${media.title}: the new copy replaced the old one at ${final.name}")
                        state.copy(localPath = final.path) to null
                    }
                }
            }
            is DownloadState.Failed -> {
                upgrading.remove(media.id)
                File(downloadDir, media.id.upgradeFileName()).let {
                    it.delete()
                    it.partialDownload().delete()
                }
                Diag.warn(
                    "download",
                    "${media.title}: the new download failed (${state.reason}); the ${kept.word} copy is kept",
                )
                kept.copy to kept.audioOnly
            }
            is DownloadState.Downloading -> kept.copy to kept.audioOnly
            else -> state to null
        }
    }

    override suspend fun cancel(id: MediaItemId) {
        markedAutomatic -= id
        val job = takeRunning(id)
        try {
            cancelStopped(id, job)
        } finally {
            doneStopping(id)
        }
    }

    private suspend fun cancelStopped(id: MediaItemId, job: Job?) {
        upgrading.remove(id)?.let { kept ->
            job?.cancelAndJoin()
            File(downloadDir, id.upgradeFileName()).let {
                it.delete()
                it.partialDownload().delete()
                it.engineWorkDir().deleteRecursively()
            }
            val request = store.request(id)
            request?.let { store.put(it.item, kept.copy, kept.audioOnly) }
            request?.let { _events.tryEmit(DownloadEvent(it.item.item, kept.copy)) }
            Diag.log(
                "download",
                "cancelled the new download of ${request?.item?.item?.title ?: id.value}; the old copy is kept"
            )
            return
        }
        // Read BEFORE the record goes: an event with no item cannot be rendered, and the
        // notification consumer takes the title off it.
        val cancelled = store.request(id)?.item?.item
        // A no-op rather than an error when nothing is running: by the time a tap arrives the
        // download may have finished, and that race must not throw at the person who tapped.
        if (job == null && store.get(id) !is DownloadState.Downloading) {
            Diag.log("download", "cancel $id: nothing was running")
            return
        }
        job?.cancelAndJoin()
        // The partial file goes too. Leaving it would be invisible bytes: no record points at it,
        // so nothing in the app could ever show it or delete it.
        val target = File(downloadDir, id.fileName())
        val partFetched = target.partialDownload()
        val removedBytes = (target.takeIf { it.exists() }?.length() ?: 0) +
            (partFetched.takeIf { it.exists() }?.length() ?: 0) +
            target.engineWorkDir().sizeOfTree()
        target.delete()
        partFetched.delete()
        target.engineWorkDir().deleteRecursively()
        store.remove(id)
        cancelled?.let { _events.tryEmit(DownloadEvent(it, DownloadState.NotDownloaded)) }
        Diag.log(
            "download",
            "cancelled ${cancelled?.title ?: id.value}, dropped ${removedBytes}B of partial file",
        )
    }

    override suspend fun retry(id: MediaItemId) {
        val request = store.request(id) ?: run {
            Diag.warn("download", "retry $id: nothing to retry, there is no record of it")
            return
        }
        val height = notes.height(id)
        Diag.log(
            "download",
            "retry audioOnly=${request.audioOnly} maxHeight=${height ?: "best"} ${request.item.item.title}"
        )
        if (phases.value[id]?.isPaused == true) stopWaiting(id)
        // Cleared first, or `download` sees a record and decides the request is already satisfied.
        store.remove(id)
        download(request.item, request.audioOnly, height)
    }

    private suspend fun stopWaiting(id: MediaItemId) {
        val job = takeRunning(id)
        try {
            job?.cancelAndJoin()
        } finally {
            doneStopping(id)
        }
        Diag.log("download", "dewidebug ${id.value}: Retry tapped while paused; starting it now from what is kept")
    }

    /**
     * Whether an existing record already covers a request. An audio-only file does
     * NOT cover a request for the full media — otherwise the queue's automatic audio
     * download would make "Download" look done when the video was never fetched.
     */
    private fun DownloadState.satisfies(audioOnly: Boolean): Boolean = when (this) {
        is DownloadState.Downloading -> true
        is DownloadState.Downloaded -> audioOnly || !this.audioOnly
        else -> false
    }

    override suspend fun delete(id: MediaItemId) {
        markedAutomatic -= id
        val job = takeRunning(id)
        try {
            deleteStopped(id, job)
        } finally {
            doneStopping(id)
        }
    }

    private suspend fun deleteStopped(id: MediaItemId, job: Job?) {
        // Stop it first if it is still going. Without this the coroutine outlived the delete and
        // wrote its next progress update straight back, so the row reappeared seconds later and the
        // bytes kept arriving — a deletion that undid itself.
        job?.cancelAndJoin()
        (store.get(id) as? DownloadState.Downloaded)?.let { deleteIfOurs(id, File(it.localPath)) }
        // Also whatever a cancelled-mid-flight download left behind, which has no record naming it —
        // including the part-fetched file, which would otherwise be resumed by a later download of
        // the same item long after this one was deleted.
        upgrading.remove(id)
        listOf(id.fileName(), id.upgradeFileName()).map { File(downloadDir, it) }.forEach { target ->
            target.delete()
            target.partialDownload().delete()
            target.engineWorkDir().deleteRecursively()
        }
        store.remove(id)
        notes.forget(id)
    }

    private suspend fun deleteIfOurs(id: MediaItemId, file: File) {
        if (mayDelete(id, file)) file.delete()
    }

    public fun incomingFile(id: MediaItemId): File = File(downloadDir.apply { mkdirs() }, id.incomingFileName())

    public suspend fun adopt(item: PlayableItem, received: File, audioOnly: Boolean): Adopted {
        val media = item.item
        if (runningLock.withLock { running.containsKey(media.id) }) {
            received.delete()
            Diag.warn("download", "\"${media.title}\": a file arrived, but it is being fetched right now; not replaced")
            return Adopted.BUSY
        }
        val existing = store.get(media.id) as? DownloadState.Downloaded
        if (existing != null && audioOnly && !existing.audioOnly) {
            received.delete()
            Diag.warn("download", "\"${media.title}\": a sound-only file arrived, but the full copy here is kept")
            return Adopted.FULLER_COPY_KEPT
        }
        val final = File(downloadDir, media.id.fileName())
        existing?.let { File(it.localPath) }?.takeIf { old -> old.path != final.path }
            ?.let { old -> deleteIfOurs(media.id, old) }
        final.delete()
        if (!received.renameTo(final)) received.copyTo(final, overwrite = true).also { received.delete() }
        val state = DownloadState.Downloaded(final.path, audioOnly).measured(media)
        store.put(item, state, audioOnly)
        _events.tryEmit(DownloadEvent(media, state))
        notes.settled(media.id)
        Diag.log("download", "adopted a file sent in for \"${media.title}\": ${final.length()}B audioOnly=$audioOnly")
        onDownloaded(item)
        return Adopted.STORED
    }

    override suspend fun noteOpened(id: MediaItemId) {
        if (store.noteOpened(id)) Diag.log("download", "opened ${id.value}: its download is marked opened now")
    }

    override suspend fun markUnreadable(id: MediaItemId, why: String) {
        val request = store.request(id)
            ?: return Diag.warn("download", "${id.value} unreadable, but there is no record")
        val file = (store.get(id) as? DownloadState.Downloaded)?.localPath?.let(::File)
        val bytes = file?.length() ?: 0L
        file?.let { deleteIfOurs(id, it) }
        store.put(request.item, DownloadState.Failed(why), request.audioOnly)
        Diag.warn(
            "download",
            "\"${request.item.item.title}\" (${bytes}B, audioOnly=${request.audioOnly}) " +
                "could not be read from the disk; " +
                "deleted and kept as a failed download to fetch again",
        )
    }

    private companion object {
        const val EVENT_BUFFER = 64

        /**
         * Why an in-flight download is failed at startup. Deliberately worded so that
         * `DownloadState.Failed.isPermanent` does not match it: the app stopping says nothing at all
         * about the media, so asking again is exactly the right thing to do.
         */
        const val INTERRUPTED = "the app stopped before the download finished"
    }

    /** Opaque, filesystem-safe name derived from the stable item id. */
    private fun MediaItemId.fileName(): String = "${value.hashCode().toUInt()}.media"

    private fun MediaItemId.upgradeFileName(): String = "${value.hashCode().toUInt()}$UPGRADE_SUFFIX"

    private fun MediaItemId.incomingFileName(): String = "${value.hashCode().toUInt()}$INCOMING_SUFFIX"
}

public enum class Adopted { STORED, BUSY, FULLER_COPY_KEPT }

private val CAUSES_THAT_KEEP_NOTHING = setOf(DownloadFailureCause.PERMANENT, DownloadFailureCause.OUT_OF_SPACE)
private const val PROGRESS_WRITE_EVERY_MS = 1_000L
private const val RECHECK_MS = 30_000L
private const val RESUME_SETTLE_MS = 2_000L
private const val MS_PER_S = 1_000L
private const val REASON_CHARS = 120
private const val MAX_AT_ONCE = 4
private const val MAX_RESUMES = 2
private const val UPGRADE_SUFFIX = ".upgrade.media"
private const val INCOMING_SUFFIX = ".incoming.part"
private const val NOTES_FILE = "download-notes.txt"
private const val NANOS_PER_MS = 1_000_000L
