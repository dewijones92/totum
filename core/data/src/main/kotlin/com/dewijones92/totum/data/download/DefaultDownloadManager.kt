package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.network.NetworkHealth
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.cause
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
    private val health: NetworkHealth = NetworkHealth.ALWAYS_GOOD,
    private val captions: CaptionKeeper = CaptionKeeper.NONE,
) : DownloadManager {

    private val notes = DownloadNotes(File(downloadDir, NOTES_FILE))

    private val phases = DownloadPhases(clockMs)

    private val cancelledMemory = MutableStateFlow(notes.cancelledIds())

    override val cancelledByUser: StateFlow<Set<MediaItemId>> = cancelledMemory.asStateFlow()

    override fun forgetCancelled(ids: Collection<MediaItemId>) {
        val gone = ids.filter { it in cancelledMemory.value }
        if (gone.isEmpty()) return
        notes.askedAgain(gone)
        cancelledMemory.value = notes.cancelledIds()
        Diag.log("download", "dewidebug forgot ${gone.size} cancel(s): the item left the queue or was asked for again")
    }

    override fun retryPlans(): Flow<Map<MediaItemId, RetryPlan>> = phases.plans

    override suspend fun learnFacts(resolved: MediaItem): Unit = store.learnFacts(resolved)

    // Replay nothing and never suspend the producer: a download must not be held up by
    // whether anyone is listening to notifications.
    private val _events = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = EVENT_BUFFER)

    override fun events(): Flow<DownloadEvent> = _events.asSharedFlow()

    private val retryLoop = DownloadRetryLoop(
        phases,
        SharedConnectivity.of(connectivity, scope),
        automaticMayUse,
        clockMs,
        health,
    ) { _events.tryEmit(it) }

    init {
        scope.launch { health.changes().collect(retryLoop::adaptTo) }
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
        val moved = BytesMovedInThisAttempt(media.id)
        var totalBytes: Long? = null
        var retryable: DownloadState.Failed? = null
        val writes = DownloadWrites(store, item)
        strategy.download(item, target, audioOnly, maxHeight).flowOn(PoliteGate.background()).collect { emitted ->
            val state = emitted.measured(media)
            if (state is DownloadState.Downloading) {
                moved.seen(state.downloadedBytes)
                bytesKept = maxOf(bytesKept, state.downloadedBytes)
                totalBytes = state.totalBytes ?: totalBytes
                if (state.downloadedBytes > 0) phases.clear(media.id)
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
            writes.record(state, recorded.first, recorded.second ?: audioOnly)
            val passesThrough = state is DownloadState.Failed || state is DownloadState.Downloading
            val told = if (passesThrough) state else recorded.first
            _events.tryEmit(DownloadEvent(media, told))
            reportOutcome(item, media, target, state)
        }
        return retryable?.let { Attempt.Failed(it, bytesKept, totalBytes) } ?: Attempt.Finished
    }

    private inner class BytesMovedInThisAttempt(private val id: MediaItemId) {
        private var first: Long? = null
        private var noted = false

        fun seen(bytes: Long) {
            val started = first ?: bytes.also { first = it }
            if (noted || bytes <= started) return
            noted = true
            notes.madeProgress(id)
            Diag.log(
                "download",
                "dewidebug ${id.value} moved bytes in this attempt ($started -> $bytes); " +
                    "its count of restarts that moved nothing starts again from zero",
            )
        }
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
                target.dropPartialDownload()
                target.engineWorkDir().deleteRecursively()
                notes.madeProgress(media.id)
                Diag.log("download", "done ${media.title} sponsorSegmentsCut=${state.sponsorSegmentsCut}")
                onDownloaded(item)
                keepCaptionsInTheBackground(item, state.audioOnly)
            }
            else -> Unit
        }
    }

    private fun keepCaptionsInTheBackground(item: PlayableItem, audioOnly: Boolean) {
        val id = item.item.id
        scope.launch {
            runCatching { captions.keep(item, audioOnly) }.onFailure {
                if (it is CancellationException) throw it
                Diag.warn("captions", "dewidebug ${id.value} keeping its captions failed; the download stands", it)
                Vitals.add("captions.keepThrew")
            }
            if (store.get(id) !is DownloadState.Downloaded) {
                Diag.log(
                    "captions",
                    "dewidebug ${id.value} was deleted while its captions were being kept; removing them",
                )
                captions.forget(id)
            }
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
        combine(store.observeAll(), phases.byItem) { states, phase ->
            if (phase.isEmpty()) states else states.mapValues { (id, state) -> state.withPhase(phase[id]) }
        }

    override fun observeDownloaded(): Flow<List<DownloadedMedia>> = store.observeDownloaded()

    override fun observeRecords(): Flow<List<DownloadRecord>> =
        combine(store.observeRecords(), phases.byItem) { rows, phase ->
            if (phase.isEmpty()) rows else rows.map { it.copy(state = it.state.withPhase(phase[it.item.item.id])) }
        }

    override fun observe(id: MediaItemId): Flow<DownloadState> =
        observeDownloads().map { it[id] ?: DownloadState.NotDownloaded }.distinctUntilChanged()

    private fun DownloadState.withPhase(phase: DownloadPhase?): DownloadState =
        if (this is DownloadState.Downloading && phase != null) copy(phase = phase) else this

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
        val word: String get() = if (copy.audioOnly) "sound" else "full"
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
                .listFiles { file ->
                    file.name.removeSuffix(ORIGIN_SUFFIX).removeSuffix(".part").endsWith(UPGRADE_SUFFIX)
                }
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
        val withdrawn = mutableListOf<MediaItemId>()
        store.observeAll().first()
            .filterValues { it is DownloadState.Downloading }
            .keys.forEach { id ->
                if (!isStranded(id)) return@forEach
                val request = store.request(id)
                if (request == null) {
                    Diag.warn("download", "dropping interrupted download ${id.value}: no record of what it was")
                    untilWritten("dropping ${id.value}") { store.remove(id) }
                    dropped += id
                } else {
                    when (resumeOrFail(request)) {
                        Recovered.RESTARTED -> restarted += id
                        Recovered.LEFT_FAILED -> failed += id
                        Recovered.WITHDRAWN -> withdrawn += id
                    }
                }
            }
        StrandedDownloads(restarted, failed, dropped, withdrawn)
    }

    private enum class Recovered { RESTARTED, LEFT_FAILED, WITHDRAWN }

    private suspend fun isStranded(id: MediaItemId): Boolean = ifStranded(id) {}

    private suspend fun ifStranded(id: MediaItemId, act: suspend () -> Unit): Boolean = runningLock.withLock {
        val stranded =
            id !in stopping && !running.containsKey(id) && store.get(id) is DownloadState.Downloading
        if (stranded) act()
        stranded
    }

    private suspend fun takeRunning(id: MediaItemId): Job? = runningLock.withLock {
        running.remove(id).also { stopping += id }
    }

    private suspend fun doneStopping(id: MediaItemId) {
        withContext(NonCancellable) { runningLock.withLock { stopping -= id } }
    }

    private suspend fun resumeOrFail(request: DownloadRequest): Recovered {
        val id = request.item.item.id
        val title = request.item.item.title
        val attempt = notes.resumedOnceMore(id)
        if (attempt > MAX_RESUMES) {
            Diag.warn(
                "download",
                "\"$title\" was interrupted by the app stopping again (fresh start $attempt); left for Retry",
            )
            val written = untilWritten("the interruption of \"$title\"") {
                ifStranded(id) { store.put(request.item, DownloadState.Failed(INTERRUPTED), request.audioOnly) }
            }
            return if (written) Recovered.LEFT_FAILED else withdrawn(title)
        }
        val height = notes.height(id)
        Diag.log(
            "download",
            "\"$title\" was interrupted by the app stopping; starting it again (fresh start $attempt of " +
                "$MAX_RESUMES) audioOnly=${request.audioOnly} maxHeight=${height ?: "best"}",
        )
        val origin = notes.originOf(id)
        val started = untilWritten("the fresh start of \"$title\"") {
            ifStranded(id) { claim(request.item, request.audioOnly, height, origin) }
        }
        return if (started) Recovered.RESTARTED else withdrawn(title)
    }

    private fun withdrawn(title: String): Recovered {
        Diag.log(
            "download",
            "dewidebug \"$title\": deleted, cancelled or asked for again while its recovery waited; left as it is",
        )
        return Recovered.WITHDRAWN
    }

    override suspend fun download(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?): Unit =
        start(item, audioOnly, maxHeight, replacing = false)

    override suspend fun replace(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?): Unit =
        start(item, audioOnly, maxHeight, replacing = true)

    private suspend fun start(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?, replacing: Boolean) {
        val media = item.item
        val held = store.get(media.id)
        val coveredByHeld = held.satisfies(audioOnly) && !(replacing && held is DownloadState.Downloaded)
        if (coveredByHeld) {
            val where = if (held is DownloadState.Downloading) "already being downloaded" else "already on the phone"
            Diag.log("download", "\"${media.title}\": $where as asked (audioOnly=$audioOnly); not fetched again")
            return
        }
        if (replacing && held is DownloadState.Downloaded) {
            Diag.log(
                "download",
                "dewidebug \"${media.title}\": asked again on purpose, so the ${held.height?.let { "${it}p " } ?: ""}" +
                    "${if (held.audioOnly) "sound" else "video"} copy already held is fetched afresh at " +
                    "audioOnly=$audioOnly maxHeight=${maxHeight ?: "best"}; " +
                    "the held copy stays until the new one lands",
            )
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
                return
            }
            val origin = currentDownloadOrigin()
            Diag.log("download", "dewidebug \"${media.title}\": starting with origin=$origin, from the asking call")
            claim(item, audioOnly, maxHeight, origin)
        }
    }

    private suspend fun claim(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?, origin: DownloadOrigin) {
        val media = item.item
        notes.asked(media.id, maxHeight)
        notes.origin(media.id, origin)
        forgetCancelOnTap(media, origin)
        running[media.id] = fetch(item, audioOnly, maxHeight, origin)
    }

    private fun forgetCancelOnTap(media: MediaItem, origin: DownloadOrigin) {
        if (origin != DownloadOrigin.HAND || media.id !in cancelledMemory.value) return
        notes.askedAgain(listOf(media.id))
        cancelledMemory.value = notes.cancelledIds()
        Diag.log("download", "dewidebug \"${media.title}\": asked for by hand, so its earlier cancel is forgotten")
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
        val name = if (kept != null) {
            DownloadFileNames.currentUpgrade(media.id)
        } else {
            DownloadFileNames.current(media.id)
        }
        val target = File(downloadDir.apply { mkdirs() }, name)
        Diag.log(
            "download",
            "start audioOnly=$audioOnly maxHeight=${maxHeight ?: "best"} ${media.title} [file=$name]" +
                (kept?.let { " (replacing the ${it.word} copy, kept until this lands)" } ?: ""),
        )
        phases.set(media.id, DownloadPhase.LookingUp(clockMs()))
        val job = scope.launch {
            try {
                carryOn(item, media, target, audioOnly, maxHeight, origin)
            } finally {
                withContext(NonCancellable) {
                    phases.dequeue(media.id)
                    phases.clear(media.id)
                    phases.dropPlan(media.id)
                }
            }
        }
        // Releasing its own claim on the way out, so the map tracks what is ACTUALLY running rather
        // than everything ever started — otherwise "cancel" would cancel an already-completed job,
        // a second request for the item could never start, and the map would grow for the life of
        // the process.
        job.invokeOnCompletion {
            scope.launch { runningLock.withLock { running.remove(media.id, job) } }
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
        val failed = retryLoop.run(media, origin) { fetchIn(item, media, target, audioOnly, maxHeight) } ?: return
        giveUp(item, media, audioOnly, failed)
    }

    private suspend fun giveUp(item: PlayableItem, media: MediaItem, audioOnly: Boolean, failed: Attempt.Failed) {
        if (failed.failure.cause in CAUSES_THAT_KEEP_NOTHING) {
            File(downloadDir, DownloadFileNames.current(media.id)).let {
                it.dropPartialDownload()
                it.engineWorkDir().deleteRecursively()
            }
        }
        untilWritten("the failure of \"${media.title}\"") { store.put(item, failed.failure, audioOnly) }
        _events.tryEmit(DownloadEvent(media, failed.failure))
    }

    private fun settledUpgrade(media: MediaItem, state: DownloadState): Pair<DownloadState, Boolean?> {
        val kept = upgrading[media.id] ?: return state to null
        return when (state) {
            is DownloadState.Downloaded -> {
                upgrading.remove(media.id)
                val final = finalFile(media.id, kept.copy)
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
                File(downloadDir, DownloadFileNames.currentUpgrade(media.id)).let {
                    it.delete()
                    it.dropPartialDownload()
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
        if (!stop(id)) Diag.log("download", "cancel $id: nothing was running")
    }

    override suspend fun cancelAll(ids: Collection<MediaItemId>) {
        val distinct = ids.distinct()
        val stopped = distinct.count { stop(it) }
        Diag.log(
            "download",
            "dewidebug cancel of ${distinct.size} item(s): $stopped stopped on the phone, " +
                "${distinct.size - stopped} had nothing running here",
        )
    }

    override fun rememberCancelled(ids: Collection<MediaItemId>) {
        val fresh = ids.filter { it !in cancelledMemory.value }
        if (fresh.isEmpty()) return
        fresh.forEach(notes::cancelledNow)
        cancelledMemory.value = notes.cancelledIds()
        Diag.log(
            "download",
            "dewidebug remembered ${fresh.size} cancel(s) (a download stopped at home, or restored from a backup)"
        )
    }

    private suspend fun stop(id: MediaItemId): Boolean {
        val job = takeRunning(id)
        try {
            return cancelStopped(id, job)
        } finally {
            doneStopping(id)
        }
    }

    private suspend fun cancelStopped(id: MediaItemId, job: Job?): Boolean {
        upgrading.remove(id)?.let { kept ->
            job?.cancelAndJoin()
            File(downloadDir, DownloadFileNames.currentUpgrade(id)).let {
                it.delete()
                it.dropPartialDownload()
                it.engineWorkDir().deleteRecursively()
            }
            val request = store.request(id)
            request?.let { store.put(it.item, kept.copy, kept.audioOnly) }
            request?.let { _events.tryEmit(DownloadEvent(it.item.item, kept.copy)) }
            Diag.log(
                "download",
                "cancelled the new download of ${request?.item?.item?.title ?: id.value}; the old copy is kept"
            )
            return true
        }
        // Read BEFORE the record goes: an event with no item cannot be rendered, and the
        // notification consumer takes the title off it.
        val cancelled = store.request(id)?.item?.item
        // A no-op rather than an error when nothing is running: by the time a tap arrives the
        // download may have finished, and that race must not throw at the person who tapped.
        if (job == null && store.get(id) !is DownloadState.Downloading) return false
        job?.cancelAndJoin()
        notes.cancelledNow(id)
        cancelledMemory.value = notes.cancelledIds()
        // The partial file goes too. Leaving it would be invisible bytes: no record points at it,
        // so nothing in the app could ever show it or delete it.
        val removedBytes = leftoversOf(id).sumOf { it.scrub() }
        store.remove(id)
        cancelled?.let { _events.tryEmit(DownloadEvent(it, DownloadState.NotDownloaded)) }
        Diag.log(
            "download",
            "cancelled ${cancelled?.title ?: id.value}, dropped ${removedBytes}B of partial file",
        )
        return true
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
        if (phases.isPaused(id)) stopWaiting(id)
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
        leftoversOf(id).forEach { it.scrub() }
        captions.forget(id)
        store.remove(id)
        notes.forget(id)
        cancelledMemory.value = notes.cancelledIds()
    }

    private suspend fun deleteIfOurs(id: MediaItemId, file: File) {
        val inOurFolder = file.absoluteFile.parentFile == downloadDir.absoluteFile
        if (inOurFolder && claimedPaths(except = id).contains(file.absolutePath)) {
            Diag.warn(
                "download",
                "dewidebug ${id.value}: ${file.name} is also the file another item's record points at; " +
                    "its record goes but the file stays",
            )
            return
        }
        if (mayDelete(id, file)) file.delete()
    }

    private suspend fun claimedPaths(except: MediaItemId): Set<String> =
        store.observeAll().first()
            .filterKeys { it != except }
            .values.filterIsInstance<DownloadState.Downloaded>()
            .mapTo(mutableSetOf()) { File(it.localPath).absolutePath }

    /**
     * Every name this item's files could have, new and pre-ADR 226, minus any file another item's record
     * holds: with the old hash-code names two ids could share a leftover, and deleting one must not take the
     * other's file.
     */
    private suspend fun leftoversOf(id: MediaItemId): List<File> {
        val claimed = claimedPaths(except = id)
        val names = listOf(
            DownloadFileNames.current(id),
            DownloadFileNames.currentUpgrade(id),
            DownloadFileNames.legacy(id),
            DownloadFileNames.legacyUpgrade(id),
        )
        return names.map { File(downloadDir, it) }.filter { file ->
            (file.absolutePath !in claimed).also { free ->
                if (!free) {
                    Diag.warn(
                        "download",
                        "dewidebug ${id.value}: left ${file.name} alone, another item's record holds it"
                    )
                }
            }
        }
    }

    private fun File.scrub(): Long {
        val bytes = (takeIf { it.exists() }?.length() ?: 0) +
            (partialDownload().takeIf { it.exists() }?.length() ?: 0) +
            engineWorkDir().sizeOfTree()
        delete()
        dropPartialDownload()
        engineWorkDir().deleteRecursively()
        return bytes
    }

    private fun finalFile(id: MediaItemId, held: DownloadState.Downloaded?): File {
        val own = held?.let { File(it.localPath) }?.takeIf { it.isOurMediaFile() }
        return own ?: File(downloadDir, DownloadFileNames.current(id))
    }

    private fun File.isOurMediaFile(): Boolean =
        absoluteFile.parentFile == downloadDir.absoluteFile && name.endsWith(MEDIA_SUFFIX) &&
            !name.endsWith(UPGRADE_SUFFIX)

    public fun incomingFile(id: MediaItemId): File =
        File(downloadDir.apply { mkdirs() }, DownloadFileNames.currentIncoming(id))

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
        val final = finalFile(media.id, existing)
        existing?.let { File(it.localPath) }?.takeIf { old -> old.path != final.path }
            ?.let { old -> deleteIfOurs(media.id, old) }
        final.delete()
        if (!received.renameTo(final)) received.copyTo(final, overwrite = true).also { received.delete() }
        val state = DownloadState.Downloaded(final.path, audioOnly).measured(media)
        store.put(item, state, audioOnly)
        _events.tryEmit(DownloadEvent(media, state))
        notes.madeProgress(media.id)
        Diag.log("download", "adopted a file sent in for \"${media.title}\": ${final.length()}B audioOnly=$audioOnly")
        onDownloaded(item)
        keepCaptionsInTheBackground(item, audioOnly)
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
        captions.forget(id)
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
}

public enum class Adopted { STORED, BUSY, FULLER_COPY_KEPT }

private val CAUSES_THAT_KEEP_NOTHING = setOf(DownloadFailureCause.PERMANENT, DownloadFailureCause.OUT_OF_SPACE)
private const val PROGRESS_WRITE_EVERY_MS = 1_000L
private const val MAX_RESUMES = 2
private const val NOTES_FILE = "download-notes.txt"
private const val NANOS_PER_MS = 1_000_000L
