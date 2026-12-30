package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.network.NetworkHealth
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.cause
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Routes every download through one [strategy] and records progress in the
 * [store]. Both pillars share this: a podcast enclosure and a video are both just a
 * [PlayableItem], and the handle says which mechanics apply.
 *
 * What it notes about the downloads is written on [disk]. The app and the Pi give it their IO threads, so that nobody
 * who taps waits for a file; without it the writing is done where [scope] runs.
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
    mayDelete: suspend (MediaItemId, File) -> Boolean = { _, _ -> true },
    private val heightOf: suspend (File) -> Int? = { null },
    private val connectivity: Connectivity = Connectivity.ALWAYS_ONLINE,
    private val automaticMayUse: (Signal) -> Boolean = { true },
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val health: NetworkHealth = NetworkHealth.ALWAYS_GOOD,
    private val captions: CaptionKeeper = CaptionKeeper.NONE,
    private val tellTooBig: (TooBigForItsSound) -> Unit = {},
    disk: CoroutineContext = EmptyCoroutineContext,
    ruleChanges: Flow<Any> = flowOf(Unit),
) : DownloadManager {

    private val notes = DownloadNotes(File(downloadDir, NOTES_FILE), scope, disk)

    private val upgrades = Upgrades(downloadDir, notes, clockMs)

    private val files = DownloadFiles(downloadDir, store, mayDelete)

    override val upgradesPending: StateFlow<Set<MediaItemId>> get() = upgrades.pending

    override val failedUpgrades: StateFlow<Map<MediaItemId, FailedUpgrade>> get() = upgrades.failed

    private val phases = DownloadPhases(clockMs)

    private val book =
        DownloadFactsBook(DownloadFactsFile(File(downloadDir, DownloadFactsFile.NAME)), clockMs, nowMs, scope, disk)

    private val told = WhatDownloadsSay(store, phases, upgrades, book, automaticMayUse, ruleChanges)

    override fun facts(): Flow<Map<MediaItemId, DownloadFacts>> = told.facts()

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

    private val toldTooBig = ConcurrentHashMap.newKeySet<MediaItemId>()

    private val gaveUpInRecovery = CopyOnWriteArrayList<DownloadEvent>()

    override fun events(): Flow<DownloadEvent> = _events.onSubscription { gaveUpInRecovery.forEach { emit(it) } }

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
        target: File,
        audioOnly: Boolean,
        height: AskedHeight?,
        origin: DownloadOrigin,
    ): Attempt {
        val media = item.item
        var lastProgressAt = Long.MIN_VALUE
        var lastPhase: DownloadPhase = DownloadPhase.Receiving
        var heldBack = 0
        var bytesKept = 0L
        val moved = BytesMoved { from, to -> beganToMove(media.id, from, to) }
        var totalBytes: Long? = null
        var retryable: DownloadState.Failed? = null
        val writes = DownloadWrites(store, item)
        if (retryLoop.rightNow(origin) == FetchRight.ALLOWED) notes.restarts.beganToFetch(media.id)
        notes.onDisk.caughtUp()
        val brake = SoundBrake(stops = notes.stopsAtAFilm(media.id)) { big ->
            if (toldTooBig.add(media.id)) tellTooBig(big)
        }
        val context = PoliteGate.background() + FetchPermit { retryLoop.rightNow(origin) } + height.mark() + brake
        val states = strategy.download(item, target, audioOnly, height?.most).braked(item, target, audioOnly)
        states.sayingWhatCame(media.id, audioOnly).flowOn(context).collect { emitted ->
            val state = emitted.measured(media).within(height).over(upgrades.copyKeptFor(media.id), audioOnly)
            if (state is DownloadState.Downloading) {
                book.heard(media.id, state)
                moved.seen(state)
                bytesKept = maxOf(bytesKept, state.downloadedBytes)
                totalBytes = state.totalBytes ?: totalBytes
                phases.heardFrom(media.id, state)
                val now = nowMs()
                val tooSoon = lastProgressAt != Long.MIN_VALUE && now - lastProgressAt < PROGRESS_WRITE_EVERY_MS
                if (tooSoon && state.phase == lastPhase) {
                    heldBack++
                    return@collect
                }
                lastProgressAt = now
                lastPhase = state.phase
                book.moved(media.id, state)
            } else if (heldBack > 0) {
                Diag.log("download", "${media.title}: $heldBack progress tick(s) not written, at most one a second")
            }
            if (state is DownloadState.Failed) {
                retryable = state
                return@collect
            }
            if (state is DownloadState.Downloaded) {
                finished(item, target, landed(media, state, writes, audioOnly))
            } else {
                if (upgrades.copyKeptFor(media.id) == null) writes.record(state, state, audioOnly)
                _events.tryEmit(DownloadEvent(media, state))
            }
        }
        return retryable?.let { Attempt.Failed(it, bytesKept, totalBytes, moved.inAll, moved.reached) }
            ?: Attempt.Finished
    }

    private fun beganToMove(id: MediaItemId, from: Long, to: Long) {
        notes.restarts.forget(id)
        Diag.log(
            "download",
            "dewidebug ${id.value} moved bytes in this attempt ($from -> $to); " +
                "its count of restarts that moved nothing starts again from zero",
        )
    }

    private suspend fun landed(
        media: MediaItem,
        state: DownloadState.Downloaded,
        writes: DownloadWrites,
        audioOnly: Boolean,
    ): DownloadState.Downloaded {
        val kept = upgrades.copyKeptFor(media.id)
        val placed = if (kept == null) state else upgrades.landed(media, state, files.finalFile(media.id, kept))
        val recorded = placed.copy(pictureStoppedAt = null)
        writes.record(state, recorded, audioOnly)
        book.ended(media.id)
        if (kept != null) upgrades.ended(media.id)
        state.pictureStoppedAt?.let { upgrades.soundLandedWithout(media.id, it) }
        _events.tryEmit(DownloadEvent(media, recorded))
        return recorded
    }

    private suspend fun finished(item: PlayableItem, target: File, state: DownloadState.Downloaded) {
        // Whatever produced the finished file, no part-fetched copy of it may
        // survive: the next fetch of this id would resume from bytes belonging to
        // a download that has already finished.
        target.dropPartialDownload()
        target.engineWorkDir().deleteRecursively()
        if (!state.audioOnly) target.keptStreamsDir().deleteRecursively()
        notes.restarts.forget(item.item.id)
        Diag.log("download", "done ${item.item.title} sponsorSegmentsCut=${state.sponsorSegmentsCut}")
        onDownloaded(item)
        keepCaptionsInTheBackground(item, state.audioOnly)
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

    override fun observeDownloads(): Flow<Map<MediaItemId, DownloadState>> = told.states()

    override fun observeDownloaded(): Flow<List<DownloadedMedia>> = told.copies()

    override fun observeRecords(): Flow<List<DownloadRecord>> = told.records()

    override fun observe(id: MediaItemId): Flow<DownloadState> =
        observeDownloads().map { it[id] ?: DownloadState.NotDownloaded }.distinctUntilChanged()

    /**
     * The coroutine fetching each item, so it can be stopped.
     *
     * Nothing held them before, which meant more than "no cancel button": [delete] on a download in
     * flight removed the record while the coroutine carried on and wrote it straight back, so the
     * row reappeared and the bytes kept coming. Guarded by a mutex because starts, cancels and
     * completions all touch this and they arrive from different coroutines.
     */
    private val running = mutableMapOf<MediaItemId, Job>()

    private val runningLock = Mutex()

    private val recovery = StrandedRecovery(
        store,
        notes,
        upgrades,
        ifIdle = { id, act -> ifIdle(id, act) },
        startAgain = { request, height, origin ->
            claim(request.item, request.audioOnly, height, origin, asItWas = true)
        },
        tell = { event ->
            val id = event.item.id
            if (id in upgrades.failed.value) book.backToTheCopyHeld(id) else book.ended(id)
            gaveUpInRecovery += event
            _events.tryEmit(event)
        },
    )

    private val stopping = mutableSetOf<MediaItemId>()

    init {
        // A "Downloading" record at startup means the process died mid-download. Its coroutine is
        // gone, so nothing will ever move it -- but DELETING it, which is what happened until
        // 2026-08-31, makes the download silently un-happen: the row disappears, the partial file
        // becomes bytes nothing points at, and whoever asked for it is told nothing. For a
        // backgrounded app that is often, because Android reclaims the process. Started again instead
        // (ADR 80), or recorded as failed when it may not be, so Library offers Retry. A fresh
        // start emits no failure: a notification for something about to be retried automatically
        // would only alarm. Giving one up does.
        scope.launch {
            upgrades.clearLeftovers()
            files.clearHalfFiles()
            recoverStranded()
        }
    }

    override suspend fun recoverStranded(): StrandedDownloads = recovery.run()

    private suspend fun ifIdle(id: MediaItemId, act: suspend () -> Unit): Boolean = runningLock.withLock {
        val idle = id !in stopping && !running.containsKey(id)
        if (idle) act()
        idle
    }

    private suspend fun takeRunning(id: MediaItemId): Job? = runningLock.withLock {
        running.remove(id).also { stopping += id }
    }

    private suspend fun doneStopping(id: MediaItemId) {
        withContext(NonCancellable) { runningLock.withLock { stopping -= id } }
    }

    override suspend fun download(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?): Unit =
        start(item, audioOnly, askedHeight(maxHeight), replacing = false)

    override suspend fun replace(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?): Unit =
        start(item, audioOnly, askedHeight(maxHeight), replacing = true)

    private suspend fun start(
        item: PlayableItem,
        audioOnly: Boolean,
        height: AskedHeight?,
        replacing: Boolean,
        asItWas: Boolean = false,
    ) {
        val media = item.item
        if (followsItsSound(item, audioOnly, height)) return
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
                    "audioOnly=$audioOnly maxHeight=${height ?: "best"}; " +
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
            val origin = currentDownloadOrigin()
            if (running.containsKey(media.id)) return askedWhileRunning(media, audioOnly, height, origin)
            Diag.log("download", "dewidebug \"${media.title}\": starting with origin=$origin, from the asking call")
            claim(item, audioOnly, height, origin, asItWas)
        }
    }

    private suspend fun askedWhileRunning(
        media: MediaItem,
        audioOnly: Boolean,
        height: AskedHeight?,
        origin: DownloadOrigin,
    ) {
        if (!audioOnly && upgrades.onlyItsSoundLanded(media.id, store.get(media.id))) {
            return videoFollows(media, height, origin)
        }
        Diag.log("download", "already fetching \"${media.title}\" — not starting a second")
    }

    private suspend fun followsItsSound(item: PlayableItem, audioOnly: Boolean, height: AskedHeight?): Boolean {
        if (audioOnly || item.handle !is PlayHandle.Video) return false
        val media = item.item
        val id = media.id
        val origin = currentDownloadOrigin()
        val heldUp = runningLock.withLock {
            if (store.get(id) !is DownloadState.Downloading || store.request(id)?.audioOnly != true) return false
            val heldUp = phases.isHeldUp(id)
            if (!heldUp) videoFollows(media, height, origin)
            heldUp
        }
        if (!heldUp) return true
        stopWaiting(id, "the video is asked for while its sound was waiting; the video is fetched instead")
        if (store.get(id) is DownloadState.Downloading) {
            files.leftoversOf(id).forEach { it.scrub() }
            store.remove(id)
        }
        return false
    }

    private suspend fun videoFollows(media: MediaItem, height: AskedHeight?, origin: DownloadOrigin) {
        notes.asked(media.id, height)
        notes.origin(media.id, origin)
        forgetCancelOnTap(media, origin)
        upgrades.videoWantedAfterTheSound(media.id)
        notes.onDisk.caughtUp()
        Diag.log(
            "download",
            "dewidebug \"${media.title}\": the video is asked for while its sound is being fetched; the video " +
                "follows when the sound has landed [origin=$origin maxHeight=${height ?: "best"}]",
        )
    }

    private suspend fun fetchVideoAskedForMeanwhile(item: PlayableItem) {
        val id = item.item.id
        val thisJob = currentCoroutineContext()[Job]
        runningLock.withLock {
            if (id in stopping || running[id] !== thisJob) return
            val audioOnly = upgrades.soundOnlyAsked(id)
            if (audioOnly != null && !store.get(id).satisfies(audioOnly)) {
                return claim(item, audioOnly, notes.height(id), notes.originOf(id), asItWas = true)
            }
            if (audioOnly != null) upgrades.ended(id)
            running.remove(id)
        }
    }

    /** [asItWas]: nobody asked for this one item now, so what was said before about a film still holds (ADR 345). */
    private suspend fun claim(
        item: PlayableItem,
        audioOnly: Boolean,
        height: AskedHeight?,
        origin: DownloadOrigin,
        asItWas: Boolean,
    ) {
        val media = item.item
        val stops = origin == DownloadOrigin.AUTOMATIC || (asItWas && notes.stopsAtAFilm(media.id))
        notes.stopAtAFilm(media.id, stops)
        notes.asked(media.id, height)
        notes.origin(media.id, origin)
        forgetCancelOnTap(media, origin)
        running[media.id] = fetch(item, audioOnly, height, origin)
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
        height: AskedHeight? = null,
        origin: DownloadOrigin = DownloadOrigin.HAND,
    ): Job {
        val media = item.item
        val kept = store.get(media.id) as? DownloadState.Downloaded
        if (kept != null) {
            upgrades.begun(media.id, kept, audioOnly)
        } else {
            upgrades.fetchedAfresh(media.id, audioOnly)
        }
        notes.onDisk.caughtUp()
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
            "start audioOnly=$audioOnly maxHeight=${height ?: "best"} ${media.title} [file=$name]" +
                (kept?.let { " (replacing the ${it.word} copy, kept until this lands)" } ?: ""),
        )
        phases.set(media.id, DownloadPhase.LookingUp(clockMs()))
        book.began(media.id, origin, audioOnly, height?.most, replaces = kept != null)
        val job = scope.launch {
            try {
                carryOn(item, media, target, audioOnly, height, origin)
            } finally {
                withContext(NonCancellable) {
                    phases.dequeue(media.id)
                    phases.clear(media.id)
                    phases.dropPlan(media.id)
                    phases.forgetTries(media.id)
                    book.stopped(media.id)
                }
            }
            fetchVideoAskedForMeanwhile(item)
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
        height: AskedHeight?,
        origin: DownloadOrigin,
    ) {
        val failed = retryLoop.run(media, origin) {
            fetchIn(item, target, audioOnly, height, origin)
        } ?: return
        giveUp(item, media, audioOnly, failed)
    }

    private suspend fun giveUp(item: PlayableItem, media: MediaItem, audioOnly: Boolean, failed: Attempt.Failed) {
        val kept = upgrades.copyKeptFor(media.id)
        if (kept != null) {
            book.backToTheCopyHeld(media.id)
            upgrades.gaveUp(media, kept, failed.failure.reason)
        } else {
            book.ended(media.id)
            val soundWanted = upgrades.soundIsAllThatIsWanted(media.id, audioOnly)
            if (failed.failure.cause in CAUSES_THAT_KEEP_NOTHING || soundWanted != audioOnly) {
                upgrades.dropFirstParts(media.id)
            }
            upgrades.ended(media.id)
            untilWritten("the failure of \"${media.title}\"") { store.put(item, failed.failure, soundWanted) }
        }
        _events.tryEmit(DownloadEvent(media, failed.failure))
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

    override suspend fun cancelsWritten(): Unit = notes.onDisk.caughtUp()

    private suspend fun stop(id: MediaItemId): Boolean {
        val job = takeRunning(id)
        try {
            return cancelStopped(id, job)
        } finally {
            doneStopping(id)
        }
    }

    private suspend fun cancelStopped(id: MediaItemId, job: Job?): Boolean {
        val held = store.get(id) as? DownloadState.Downloaded
        if (held != null && upgrades.soundOnlyAsked(id) != null) {
            job?.cancelAndJoin()
            val dropped = upgrades.clearFiles(id)
            upgrades.ended(id)
            book.backToTheCopyHeld(id)
            rememberCancelled(listOf(id))
            notes.onDisk.caughtUp()
            val media = store.request(id)?.item?.item
            media?.let { _events.tryEmit(DownloadEvent(it, store.get(id))) }
            Diag.log(
                "download",
                "cancelled the new download of ${media?.title ?: id.value}, dropped ${dropped}B; the old copy is kept",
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
        upgrades.ended(id)
        notes.cancelledNow(id)
        cancelledMemory.value = notes.cancelledIds()
        notes.onDisk.caughtUp()
        // The partial file goes too. Leaving it would be invisible bytes: no record points at it,
        // so nothing in the app could ever show it or delete it.
        val removedBytes = files.leftoversOf(id).sumOf { it.scrub() }
        store.remove(id)
        book.forget(id)
        cancelled?.let { _events.tryEmit(DownloadEvent(it, DownloadState.NotDownloaded)) }
        Diag.log(
            "download",
            "cancelled ${cancelled?.title ?: id.value}, dropped ${removedBytes}B of partial file",
        )
        return true
    }

    override suspend fun retry(id: MediaItemId): Unit = tryAgain(id, asItWas = false)

    override suspend fun retryAll(ids: Collection<MediaItemId>) {
        Diag.log(
            "download",
            "dewidebug all ${ids.size} failed download(s) tried again over any network, none a yes to a film",
        )
        ids.forEach { tryAgain(it, asItWas = true) }
    }

    private suspend fun tryAgain(id: MediaItemId, asItWas: Boolean) {
        val request = store.request(id) ?: run {
            Diag.warn("download", "retry $id: nothing to retry, there is no record of it")
            return
        }
        val height = notes.height(id)
        val audioOnly = upgrades.lastAsked(id) ?: request.audioOnly
        Diag.log(
            "download",
            "retry audioOnly=$audioOnly maxHeight=${height ?: "best"} ${request.item.item.title}"
        )
        if (phases.isPaused(id)) stopWaiting(id, "Retry tapped while paused; starting it now from what is kept")
        if (store.get(id) is DownloadState.Downloaded) {
            Diag.log("download", "dewidebug ${id.value}: a copy is held, so it stays until the new one lands")
            return start(request.item, audioOnly, height, replacing = true, asItWas)
        }
        if (audioOnly != request.audioOnly) files.leftoversOf(id).forEach { it.scrub() }
        // Cleared first, or `download` sees a record and decides the request is already satisfied.
        store.remove(id)
        start(request.item, audioOnly, height, replacing = false, asItWas)
    }

    override suspend fun retryMany(ids: Collection<MediaItemId>) {
        val origins = ids.associateWith(notes::originOf)
        val each = origins.values.groupingBy { it }.eachCount()
        Diag.log("download", "dewidebug retry of ${ids.size} at once, each by the network rule it had: $each")
        origins.forEach { (id, origin) -> withDownloadOrigin(origin) { tryAgain(id, asItWas = true) } }
    }

    private suspend fun stopWaiting(id: MediaItemId, why: String) {
        val job = takeRunning(id)
        try {
            job?.cancelAndJoin()
        } finally {
            doneStopping(id)
        }
        Diag.log("download", "dewidebug ${id.value}: $why")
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
        val at = (store.get(id) as? DownloadState.Downloaded)?.localPath
        if (at != null) files.deleteIfOurs(id, File(at))
        // Also whatever a cancelled-mid-flight download left behind, which has no record naming it —
        // including the part-fetched file, which would otherwise be resumed by a later download of
        // the same item long after this one was deleted.
        upgrades.ended(id)
        files.leftoversOf(id).forEach { it.scrub() }
        captions.forget(id)
        val last = (store.remove(id) as? DownloadState.Downloaded)?.localPath
        if (last != null && last != at) {
            Diag.log("download", "dewidebug ${id.value} was moved from $at to $last while being deleted")
            files.deleteIfOurs(id, File(last))
        }
        notes.forget(id)
        book.forget(id)
        cancelledMemory.value = notes.cancelledIds()
    }

    /** A new file at every call, so whoever is given one may delete it without looking who else is sending the item. */
    public fun incomingFile(id: MediaItemId): File =
        File(downloadDir.apply { mkdirs() }, DownloadFileNames.currentIncoming(id, UUID.randomUUID().toString()))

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
        notes.failedUpgrades.remove(media.id)
        val final = files.finalFile(media.id, existing)
        existing?.let { File(it.localPath) }?.takeIf { old -> old.path != final.path }
            ?.let { old -> files.deleteIfOurs(media.id, old) }
        final.delete()
        if (!received.renameTo(final)) received.copyTo(final, overwrite = true).also { received.delete() }
        val state = DownloadState.Downloaded(final.path, audioOnly).measured(media)
        store.put(item, state, audioOnly)
        book.forget(media.id)
        _events.tryEmit(DownloadEvent(media, state))
        notes.restarts.forget(media.id)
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
        file?.let { files.deleteIfOurs(id, it) }
        captions.forget(id)
        store.put(request.item, DownloadState.Failed(why), request.audioOnly)
        book.ended(id)
        Diag.warn(
            "download",
            "\"${request.item.item.title}\" (${bytes}B, audioOnly=${request.audioOnly}) " +
                "could not be read from the disk; " +
                "deleted and kept as a failed download to fetch again",
        )
    }

    private companion object {
        const val EVENT_BUFFER = 64
    }
}

public enum class Adopted { STORED, BUSY, FULLER_COPY_KEPT }

private val CAUSES_THAT_KEEP_NOTHING = setOf(DownloadFailureCause.PERMANENT, DownloadFailureCause.OUT_OF_SPACE)
private const val PROGRESS_WRITE_EVERY_MS = 1_000L
private const val NOTES_FILE = "download-notes.txt"
private const val NANOS_PER_MS = 1_000_000L
