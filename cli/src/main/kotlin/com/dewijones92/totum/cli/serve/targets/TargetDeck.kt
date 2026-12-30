package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.cli.serve.KaraokeHidden
import com.dewijones92.totum.cli.serve.LogOnChange
import com.dewijones92.totum.cli.serve.power.OffAnswer
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.applying
import com.dewijones92.totum.data.queue.placingRun
import com.dewijones92.totum.data.queue.refusal
import com.dewijones92.totum.data.queue.stampedSince
import com.dewijones92.totum.data.targets.CaptionsAsk
import com.dewijones92.totum.data.targets.KeepAwake
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.StillPictures
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetCaptions
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetLook
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetReporting
import com.dewijones92.totum.data.targets.TargetSleepAsk
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetTrouble
import com.dewijones92.totum.data.targets.TroubleKind
import com.dewijones92.totum.data.targets.keepsItsPlace
import com.dewijones92.totum.data.targets.needsTheDeviceOn
import com.dewijones92.totum.data.targets.nextAfterEnd
import com.dewijones92.totum.data.targets.onATarget
import com.dewijones92.totum.data.targets.toSnapshot
import com.dewijones92.totum.data.targets.toTarget
import com.dewijones92.totum.data.targets.toTargetEntry
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.SegmentSkip
import com.dewijones92.totum.domain.isNearlyFinished
import com.dewijones92.totum.domain.isStill
import com.dewijones92.totum.domain.picture
import com.dewijones92.totum.domain.skipsSilence
import com.dewijones92.totum.playback.CaptionChoice
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.cast.PictureStallJudge
import com.dewijones92.totum.playback.cast.control.DeviceTries
import com.dewijones92.totum.playback.cast.control.FreshAddressOnce
import com.dewijones92.totum.playback.cast.control.MovedOn
import com.dewijones92.totum.playback.cast.control.PauseMirror
import com.dewijones92.totum.playback.cast.control.PauseVerdict
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.random.Random

@Suppress("TooManyFunctions", "LargeClass")
internal class TargetDeck(
    initial: Target,
    private val player: TargetPlayer,
    private val link: TargetLink,
    private val sounds: TargetSounds,
    file: File,
    private val random: Random = Random.Default,
    private val lookAhead: (PlayableItem) -> Unit = {},
    private val reporter: ProgressReporter = ProgressReporter.NONE,
    private val ownerId: () -> String? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
    private val volumeControl: TargetVolume? = null,
    private val keeper: TargetKeeper? = null,
    private val places: DevicePlacesKeeper? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    @Volatile
    private var target: Target = initial
    private val store = DeckStore(file)
    private val lock = Mutex()
    private var queue = QueueSnapshot()

    @Volatile
    private var closed = false

    @Volatile
    private var playing = false
    private var ended = false
    private var destination: String? = null
    private var problem: Problem? = null
    private var unreachableInARow = 0
    private val tries = DeviceTries()
    private val movedOn = MovedOn()
    private var stoppedNotice: String? = null
    private var volumeProblem: Problem? = null
    private var starting = false
    private var pending: PendingStart? = null
    private var placeMs = 0L
    private var lastSeenMs: Long? = null
    private var movedAtMs = 0L
    private val pictureJudge = PictureStallJudge()
    private var showsPicture = false
    private var lastPictureKind: PictureStallJudge.Kind? = null
    private val sending = DeckSending(target.label, target.kind, clock).also {
        (player as? TellsWhatItSends)?.tellsWhatItSendsTo(it.recorder)
    }
    private val startTimes = DeckStartTimes(target.id, clock, onHeard = sending::plays)
    private var early: EarlyLookUp? = null
    private var sound = SoundSettings()
    private var loadedSound: SoundSettings? = null
    private var repeat = RepeatMode.OFF
    private var captionChoice = CaptionChoice()
    private val captions = DeckCaptions(target.id, player)
    private var drops = 0
    private var startedAtMs = 0L
    private var startGeneration = 0L
    private var resolving: Resolving? = null
    private var attemptedIndex: Int? = null

    private var stillTold = false
    private var linkMisses = 0
    private var linkUnknowns = 0
    private val unknownLooks = LogOnChange("targets")
    private val hiddenLooks = LogOnChange("targets")
    private var audioRetriedItem: String? = null
    private var audioRetriedAtMs = 0L
    private val freshAddress = FreshAddressOnce(clock)
    private val provenance = Provenances()
    private val edits = DeckEdits(target.id)
    private var reachedAhead: String? = null
    private val startPlaces = StartPlaces(target.id, clock)
    private val loadingPlace = LoadingPlace(target.id, startPlaces::refused, clock)
    private val sleep = DeckSleep(
        label = target.label,
        scope = scope,
        clock = clock,
        player = player,
        volume = volumeControl,
        playback = {
            SleepPlayback(
                queue.current?.itemId(),
                playerPlace(),
                player.durationMs ?: queue.current?.item?.item?.duration?.inWholeMilliseconds,
                isLive(),
            )
        },
        pause = { lock.withLock { pausePlaying().also { save() } } },
        switchOff = { lock.withLock { switchedOffBySleep() } },
        stop = { lock.withLock { stoppedBySleep() } },
    )

    private val brokenOff = BrokenOffPlaces(target.id)
    private val skips = DeckSkips(target.id, scope, clock, sounds::segmentsFor, ::lookForASkip)
    private val pauses = PauseMirror(clock)
    private val pauseWaits = LogOnChange("targets")

    init {
        restore()
    }

    private fun shownProblem(): Problem? {
        val held = problem ?: return null
        if (held === notSwitchedOff && link.power == TargetPower.ASLEEP) return null
        val itemId = held.trouble.itemId ?: return held
        if (queue.entries.any { it.itemId() == itemId }) return held
        hiddenLooks.log(
            "item-problem",
            "$itemId:${held.trouble.kind}",
            "dewidebug ${target.id}: not showing the ${held.trouble.kind} problem about $itemId, it left the queue " +
                "[queue=${queue.entries.size} item(s) at=${queue.currentIndex}] (\"${held.text}\")",
        )
        return null
    }

    private fun shownNotice(): String? {
        val note = player.notice ?: return null
        if (holdsItem()) return note
        hiddenLooks.log(
            "player-notice",
            note,
            "dewidebug ${target.id}: not showing the player's note, it describes an item and none is held " +
                "[item=${queue.current?.itemId()} linked=${destination != null} playing=$playing] (\"$note\")",
        )
        return null
    }

    private var shownEntries: List<TargetEntry>? = null
    private var shownRevision = clock()

    @Synchronized
    private fun revisionOf(entries: List<TargetEntry>): Long {
        if (entries != shownEntries) {
            shownRevision++
            shownEntries = entries
            Diag.log(
                "targets",
                "dewidebug ${target.id}: its entries changed, revision now $shownRevision (${entries.size} entries)",
            )
        }
        return shownRevision
    }

    private val builtRows = AtomicLong()

    val rowsBuilt: Long get() = builtRows.get()

    private fun rowOf(entry: QueueEntry): TargetEntry {
        builtRows.incrementAndGet()
        return provenance.stamp(entry.toTargetEntry())
    }

    private fun shown(): List<TargetEntry> = queue.entries.map(::rowOf)

    /** For the plays journal: one row, and the length only when it can say that the item finished. */
    fun look(): TargetLook {
        val current = queue.current
        val look = TargetLook(target, current?.let(::rowOf), playing, starting, positionNow(), live = isLive())
        if (look.settledPlaying || look.live || look.positionMs <= 0) return look
        return look.copy(durationMs = current?.let(::lengthOf))
    }

    private fun lengthOf(entry: QueueEntry): Long? = player.durationMs ?: entry.item.item.duration?.inWholeMilliseconds

    fun state(): TargetState {
        val entries = shown()
        return stateOf(entries, revisionOf(entries))
    }

    private fun stateOf(entries: List<TargetEntry>, revision: Long): TargetState = TargetState(
        target = target,
        entries = entries,
        revision = revision,
        at = queue.currentIndex,
        playing = playing,
        positionMs = positionNow(),
        durationMs = queue.current?.takeUnless { isLive() }?.let(::lengthOf),
        volume = volumeNow(),
        volumeMode = volumeControl?.mode,
        keepAwake = keeper?.state,
        linked = destination != null,
        problem = (shownProblem()?.text ?: stoppedNotice ?: shownNotice())?.let(KaraokeHidden::hide),
        sound = sound,
        repeat = repeat,
        live = isLive(),
        power = link.power ?: player.power,
        switchedOnByHand = link.switchedOnByHand,
        starting = starting,
        trouble = shownProblem()?.trouble?.let { it.copy(reason = it.reason?.let(KaraokeHidden::hide)) },
        sleep = sleep.state(),
        startsApp = link.startsApp,
        canSwitchOff = link.canSwitchOff,
        alsoWakes = link.alsoWakes.takeIf { destination == null },
        shownOn = link.shownOn,
        powerNote = if ((link.power ?: player.power) == TargetPower.WAKING) link.powerNote else null,
        plays = player.plays,
        captions = captions.state(captionChoice),
        nextStack = queue.nextStack?.toTarget(),
        anchor = queue.anchor?.value.takeIf { queue.currentIndex < 0 },
        skips = skips.state(),
        lastStart = startTimes.state(),
        sendingText = sending.text(at = queue.current?.itemId())?.let(KaraokeHidden::withoutPages),
        startsAt = startPlaces.startsAt({ entries.mapTo(HashSet()) { it.item.itemId } }, queue.current?.itemId()),
        carriedOn = startPlaces.carriedOn(queue.current?.itemId()).takeIf { destination != null },
    )

    private fun positionNow(): Long {
        val place = (if (queue.current != null) playerPlace() else null) ?: placeMs
        return if (player.outOfTouch) place.coerceAtMost(lengthNow() ?: place) else place
    }

    /** While the device is out of touch its place is a guess. That is shown, and never kept or reported. */
    private fun heardPlace(): Long? = if (player.outOfTouch) null else playerPlace()

    private fun keptPlace(): Long = queue.current?.let { heardPlace() } ?: placeMs

    private class PlayerRead(val itemId: String, val placeMs: Long)

    @Volatile
    private var lastPlayerRead: PlayerRead? = null

    @Volatile
    private var advancingWhilePausedLogged = false

    private fun notePlayerRead(read: Long?) {
        val itemId = queue.current?.itemId() ?: return
        if (read == null || read <= 0 || loadingPlace.isLoading) return
        if (movedOn.hasMovedAt(read) && playing) tries.played()
        val climbedFrom = lastPlayerRead?.takeIf { it.itemId == itemId }?.placeMs
            ?.takeIf { read >= it + ADVANCING_MIN_MS }
        if (!playing && !advancingWhilePausedLogged && climbedFrom != null) {
            advancingWhilePausedLogged = true
            Diag.warn(
                "targets",
                "dewidebug ${target.id}: the player's place went ${climbedFrom}ms -> ${read}ms while the deck " +
                    "believes it paused, so the device is playing on its own (a remote, not this phone) " +
                    "[item=$itemId heldPlace=${placeMs}ms]",
            )
        }
        lastPlayerRead = PlayerRead(itemId, read)
    }

    private fun forgetPlayerRead(why: String) {
        if (lastPlayerRead != null) {
            Diag.log("targets", "dewidebug ${target.id}: forgetting the player's last place ($why)")
        }
        lastPlayerRead = null
        advancingWhilePausedLogged = false
    }

    private fun playerPlace(): Long? {
        val read = player.positionMs
        if (!player.outOfTouch) notePlayerRead(read)
        val wasLoading = loadingPlace.isLoading
        val place = loadingPlace.place(read, playing)
        val holdJustEnded = wasLoading && !loadingPlace.isLoading
        if (place != null && !loadingPlace.isLoading) queue.current?.let { startTimes.placeRead(it.itemId(), place) }
        if (place != 0L || placeMs <= 0L || holdJustEnded) {
            zeroReadsIgnored = 0
            return place
        }
        zeroReadsIgnored++
        if (zeroReadsIgnored == 1 || zeroReadsIgnored % ZERO_READ_LOG_EVERY == 0) {
            Diag.warn(
                "targets",
                "dewidebug ${target.id}: the receiver reads 0ms but the held place is ${placeMs}ms " +
                    "[playing=$playing starting=$starting loading=${loadingPlace.isLoading}]; a receiver that is " +
                    "idle or asleep reads 0, so keeping ${placeMs}ms (ignored $zeroReadsIgnored time(s) in a row)",
            )
        }
        return null
    }

    @Volatile
    private var zeroReadsIgnored = 0

    @Volatile
    private var lastSeekAskedMs: Long? = null

    private fun volumeNow(): Int? = volumeControl?.percent ?: player.volumePercent

    private fun isLive(): Boolean = queue.current?.item?.item?.contentKind == MediaContentKind.LIVE || player.live

    suspend fun enqueue(request: TargetQueueRequest): EnqueueResult {
        val accepted = accept(request)
        if (accepted is EnqueueResult.Accepted) startPending()
        return if (accepted is EnqueueResult.Accepted) EnqueueResult.Accepted(state()) else accepted
    }

    suspend fun accept(request: TargetQueueRequest): EnqueueResult = lock.withLock {
        val accepted = acceptLocked(request)
        val ask = request.sleep?.takeIf { it.kind == SleepKind.AFTER_TIME }
        if (accepted is EnqueueResult.Accepted && ask != null) {
            Diag.log(
                "targets",
                "dewidebug ${target.id}: the queue came with its own timer (${ask.seconds}s, treat=${ask.treat}), " +
                    "set before anything plays",
            )
            armSleep(ask)
            EnqueueResult.Accepted(state())
        } else {
            accepted
        }
    }

    private fun nothingPlayable(request: TargetQueueRequest, refusal: String?): EnqueueResult.Refused {
        val because = refusal?.let { ": $it" }.orEmpty()
        Diag.warn(
            "targets",
            "${target.id}: nothing playable in a ${request.mode} of ${request.items.size}$because",
        )
        return EnqueueResult.Refused("❌ Nothing in that was playable on ${target.label}$because")
    }

    private fun playableHere(request: TargetQueueRequest): Pair<List<PlayableItem>, String?> {
        val asked = request.playables(random, target.id)
        val refusals = asked.mapNotNull { item ->
            (StillPictures.refusal(target.kind, item) ?: player.refuses(item))?.let { item to it }
        }
        if (refusals.isNotEmpty()) {
            Diag.warn(
                "targets",
                "${target.id}: ${refusals.size} of ${asked.size} item(s) left out, ${refusals.first().second} " +
                    "(first: ${refusals.first().first.item.id.value})",
            )
        }
        return (asked - refusals.map { it.first }.toSet()) to refusals.firstOrNull()?.second
    }

    private fun acceptLocked(request: TargetQueueRequest): EnqueueResult {
        val (playable, refusal) = playableHere(request)
        val wanted = playable.distinctBy { it.item.id }
        if (wanted.size < playable.size) {
            Diag.log(
                "targets",
                "dewidebug ${target.id}: ${request.mode} named ${playable.size - wanted.size} item(s) more than " +
                    "once; a queue holds each item once, so the first of each is kept",
            )
        }
        if (wanted.isEmpty()) return nothingPlayable(request, refusal)
        notePlaceIfPlaying()
        val group = request.group
        problem = null
        playingAgain("a queue was sent to it")
        request.repeat?.let(::setRepeat)
        skips.categoriesAsked(request.skipCategories)
        provenance.note(wanted, request.from, ownerId(), request.loop)
        request.from?.let { from -> places?.sentAgain(from.id, wanted.map { it.item.id.value }) }
        val lookingUp = placedOnTheItemBeingLookedUp(request)
        val currentEnded = ended && !lookingUp
        val hasCurrentItem = queue.current != null || pending != null
        val before = queue
        startPlaces.keepOnly(before.itemIds())
        val placed = if (request.mode == QueueMode.REPLACE) {
            QueueSnapshot(wanted.map { QueueEntry(it, group) })
        } else {
            before.placingRun(PlayPlacement.of(request.mode), wanted, group)
        }
        queue = placed.stampedSince(before, Instant.ofEpochMilli(clock()))
        val somethingLoaded = PlayPlacement.somethingLoaded(hasCurrentItem, currentEnded = currentEnded)
        val starts = request.mode == QueueMode.REPLACE ||
            PlayPlacement.of(request.mode).startsRun(somethingPlaying = somethingLoaded)
        Diag.log(
            "targets",
            "${target.id}: ${request.mode} ${wanted.size} item(s) group=${group?.title} shuffle=${request.shuffle} " +
                "from=${request.from?.label}(owner=${request.from?.id == ownerId()}) " +
                "startItem=${request.startItemId} " +
                "startAtMs=${request.startAtMs} queue=${queue.entries.size} playing=$playing " +
                "accepted, ${if (starts) "starting it next" else "nothing to start"}",
        )
        Diag.log(
            "targets",
            "dewidebug ${target.id}: place-all ${request.mode} x${wanted.size}: " +
                "${PlayPlacement.loadedReason(hasCurrentItem, currentEnded = currentEnded)} " +
                "[playing=$playing hadCurrentItem=$hasCurrentItem startWaiting=${pending != null} " +
                "currentEnded=$ended] -> " +
                if (starts) "the run starts" else "the run only queues",
        )
        val overruled = startPlaces.sent(request.sentPlaces(wanted, goesOnWith = before.current?.takeUnless { starts }))
        brokenOff.overruled(request.places.orEmpty().filterValues { it == 0L }.mapValues { null })
        if (starts) {
            forgetSeekAsked("a queue was sent to it that starts a new run")
            supersedeStart("a new run was queued to start")
            val first = queue.entries.indexOfFirst {
                it.item.item.id.value == (request.startItemId ?: wanted.first().item.id.value)
            }
            val at = first.coerceAtLeast(0)
            val startId = queue.entries[at].itemId()
            val ask = if (request.shuffle) {
                StartAsk.ItsPlace
            } else {
                StartAsk.ByThePhone(brokenOff.askedByThePhone(startId, request.startAtMs))
            }
            pending = PendingStart(startId, at, ask, clock())
            starting = true
        }
        brokenOff.overruled(overruled - pending?.itemId.orEmpty())
        startWhereTheyBrokeOff()
        save()
        return EnqueueResult.Accepted(state())
    }

    private fun startWhereTheyBrokeOff() {
        val queued = queue.itemIds()
        brokenOff.saved().filter { it.itemId in queued }.forEach { startPlaces.holds(it.itemId, it.placeMs) }
    }

    private fun placedOnTheItemBeingLookedUp(request: TargetQueueRequest): Boolean {
        val lookingUp = resolving ?: return false
        val lookingUpAt = indexOfItem(lookingUp.itemId, queue.currentIndex.coerceAtLeast(0)) ?: return false
        if (lookingUpAt != queue.currentIndex) {
            Diag.log(
                "targets",
                "dewidebug ${target.id}: ${request.mode} arrived while ${lookingUp.itemId} (#$lookingUpAt) is being " +
                    "looked up, so that item is the place, not #${queue.currentIndex} [playing=$playing]",
            )
            queue = queue.copy(currentIndex = lookingUpAt)
        }
        return true
    }

    suspend fun startPending() {
        val wanted = lock.withLock { pending } ?: return
        beginLookUpBesideTheLink(wanted)
        reachingFirst(needsLink = true, because = "the waiting start of ${wanted.itemId}") {
            if (pending === wanted) startPendingLocked() else startCalledOff(wanted)
        }
    }

    private suspend fun beginLookUpBesideTheLink(wanted: PendingStart) {
        lock.withLock {
            if (pending !== wanted || destination != null) return
            val index = indexOfPending(wanted) ?: return
            val item = queue.entries[index].item
            val picture = wantsPicture(item)
            Diag.log(
                "targets",
                "${target.id}: looking up ${item.item.id.value} while the link is still being made " +
                    "(waited ${clock() - wanted.acceptedAtMs}ms since the request was accepted)",
            )
            early = EarlyLookUp(
                item.item.id.value,
                picture,
                clock(),
                scope.async { runCatching { lookUp(item, picture) } },
            )
        }
    }

    private fun wantsPicture(item: PlayableItem): Boolean =
        target.kind.hasPicture && !sound.audioOnly && item.picture != Picture.NO

    private suspend fun startCalledOff(wanted: PendingStart) {
        early?.result?.cancel()
        early = null
        val handBack = pending == null && destination == null && reachedAhead != null
        Diag.log(
            "targets",
            "${target.id}: the start of ${wanted.itemId} was called off while it linked, so nothing is played " +
                "(another start waiting=${pending != null}, handing the link back=$handBack)",
        )
        if (handBack) link.release()
    }

    private fun cancelPending(why: String) {
        val was = pending ?: return
        pending = null
        starting = false
        Diag.log("targets", "${target.id}: the waiting start of ${was.itemId} was called off: $why")
    }

    private fun dropPendingIfGone() {
        val waiting = pending ?: return
        if (queue.entries.none { it.itemId() == waiting.itemId }) cancelPending("it left the queue")
    }

    private fun indexOfPending(start: PendingStart): Int? {
        val ids = queue.entries.map { it.itemId() }
        if (ids.getOrNull(start.index) == start.itemId) return start.index
        return ids.indices.filter { ids[it] == start.itemId }.minByOrNull { abs(it - start.index) }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun startGuarded(index: Int, asked: StartAsk, because: String, acceptedAtMs: Long? = null) {
        if (closed) return Diag.log("targets", "dewidebug ${target.id}: closed, so nothing is started ($because)")
        attemptedIndex = null
        startTimes.begin(acceptedAtMs)
        try {
            startAt(index, asked)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failedAt = attemptedIndex ?: index
            val entry = queue.entries.getOrNull(failedAt)
            Diag.warn(
                "targets",
                "dewidebug ${target.id}: starting item $failedAt ${entry?.itemId()} ($because, began at item " +
                    "$index) threw and was caught; " +
                    "the deck stays up, stops what the device was playing and shows it as a problem " +
                    "[wasPlaying=$playing at=${queue.currentIndex} queue=${queue.entries.size} item(s)]",
                e,
            )
            problem = TroubleWords.problem(
                target.label,
                TargetTrouble(TroubleKind.COULD_NOT_PLAY, entry?.itemId(), "${e.message}"),
                entry?.item?.item?.title,
            )
            runCatching { player.stop() }.onFailure {
                Diag.warn("targets", "dewidebug ${target.id}: the player could not be stopped after that", it)
            }
            loadingPlace.clear("the start of item $failedAt threw")
            forgetSeekAsked("the start of item $failedAt threw")
            playing = false
        }
    }

    private suspend fun startPendingLocked() {
        val start = pending ?: return
        pending = null
        val index = indexOfPending(start)
        if (index == null) {
            starting = false
            Diag.log("targets", "${target.id}: the waiting start of ${start.itemId} found it gone, nothing played")
            return
        }
        if (index != start.index) {
            Diag.log(
                "targets",
                "${target.id}: the waiting start of ${start.itemId} was at ${start.index}, it is at $index now",
            )
        }
        try {
            startGuarded(index, start.ask, "the waiting start", start.acceptedAtMs)
        } finally {
            starting = pending != null
            early?.result?.cancel()
            early = null
        }
        Diag.log("targets", "${target.id}: start of item $index done, playing=$playing ${startTimes.line()}")
    }

    suspend fun control(control: TargetControl): TargetState =
        if (control.action == TargetAction.VOLUME) {
            volumeChanged(control)
        } else {
            reachingFirst(control.needsTheDeviceOn, because = "${control.action}") {
                controlLocked(control)
            }
        }

    private suspend fun volumeChanged(control: TargetControl): TargetState {
        val wanted = control.volume?.coerceIn(0, MAX_VOLUME)
        Diag.log("targets", "${target.id}: VOLUME wanted=$wanted at=${queue.currentIndex} playing=$playing")
        if (wanted != null) setVolumeFromThePhone(wanted)
        return state()
    }

    private suspend fun setVolumeFromThePhone(wanted: Int) {
        val followed = sleep.personSetVolume(wanted)
        val refusal = if (followed || volumeControl != null) null else player.volumeRefusal()
        if (refusal != null) {
            Diag.warn("targets", "${target.id}: volume $wanted NOT set: $refusal")
            val text = "⚠️ Couldn't set ${target.label}'s volume to $wanted: $refusal"
            volumeProblem = Problem(TargetTrouble(TroubleKind.WONT_WAKE, reason = text), text).also { problem = it }
            return
        }
        Diag.log("targets", "${target.id}: volume set to $wanted from the phone, followed by a fade=$followed")
        if (!followed) volumeControl?.set(wanted) ?: player.volume(wanted)
        volumeProblem?.let { stale -> if (problem === stale) problem = null }
        volumeProblem = null
    }

    @Suppress("CyclomaticComplexMethod")
    private suspend fun controlLocked(control: TargetControl): TargetState {
        Diag.log(
            "targets",
            "${target.id}: ${control.action} index=${control.index} at=${queue.currentIndex} playing=$playing"
        )
        if (control.needsTheDeviceOn && offSinceTheLastConnect) return staysOff(control)
        if (control.action in PLAY_AGAIN_ACTIONS || control.edit?.startsAnItem == true) {
            playingAgain("${control.action} was asked")
        }
        val index = if (control.action in INDEXED_ACTIONS) indexOf(control) else control.index
        when (control.action) {
            TargetAction.PLAY -> {
                problem = null
                resume()
            }
            TargetAction.PAUSE -> pausePlaying()
            TargetAction.NEXT -> moveTo(queue.place + 1)
            TargetAction.PREVIOUS -> moveTo((queue.place - 1).coerceAtLeast(0))
            TargetAction.JUMP -> index?.let { moveTo(it) }
            TargetAction.SEEK -> control.positionMs?.let { seekRequested(it, control.itemId) }
                ?: control.itemIds?.forEach { seekRequested(0L, it) }
            TargetAction.VOLUME -> Unit
            TargetAction.STOP -> {
                problem = null
                finish("stopped")
            }
            TargetAction.REMOVE ->
                control.itemIds?.let { edit(QueueEdit.Remove(it), stopIfCurrent = control.stopIfCurrent) }
                    ?: index?.let { removeAt(it) }
            TargetAction.SOUND -> control.sound?.let { changeSound(it) }
            TargetAction.REPEAT -> control.repeat?.let(::setRepeat)
            TargetAction.WAKE -> woken()
            TargetAction.SLEEP -> control.sleep?.let { armSleep(it) }
            TargetAction.SWITCH_OFF -> switchedOff()
            TargetAction.CAPTIONS -> control.captions?.let(::changeCaptions)
            TargetAction.PLACE_IN_ORDER -> control.itemIds?.let { edit(QueueEdit.InOrder(it)) }
            TargetAction.RESTORE_ORDER -> control.itemIds?.let { edit(QueueEdit.SetOrder(it)) }
            TargetAction.PLACE_CURRENT_AFTER -> control.itemId?.let {
                edit(QueueEdit.CurrentAfter(it), control.playingId)
            }
            TargetAction.EDIT -> control.edit?.let { edit(it, control.playingId, control.stopIfCurrent) }
            TargetAction.UNDO -> undoEdit(control.revision)
        }
        save()
        return state()
    }

    private fun seekRequested(positionMs: Long, askedId: String?) {
        val currentId = queue.current?.itemId()
        if (askedId != null && currentId != askedId) {
            Diag.log(
                "targets",
                "dewidebug ${target.id}: $askedId is to start at ${positionMs}ms; the player stays on $currentId",
            )
            if (positionMs == 0L) {
                brokenOff.sought(askedId, 0L)
                startPlaces.sought(askedId, 0L, null)
            }
            return
        }
        Diag.log("targets", "dewidebug ${target.id}: seek to ${positionMs}ms asked, held place was ${placeMs}ms")
        seekTo(positionMs)
        noteThePlaceSoughtTo(positionMs)
        skips.sought(positionMs)
    }

    private fun noteThePlaceSoughtTo(ms: Long) {
        val item = queue.current?.takeIf { it.item.keepsItsPlace && !isLive() && !provenance.loops(it.itemId()) }
        if (item != null) startPlaces.sought(item.itemId(), ms, lengthNow())
    }

    private fun seekTo(ms: Long) {
        pauses.asked()
        player.seek(ms)
        lastSeekAskedMs = ms
        placeMs = ms
        movedOn.soughtTo(ms)
        queue.current?.let { brokenOff.sought(it.itemId(), ms) }
        forgetPlayerRead("a seek to ${ms}ms")
        if (loadingPlace.isLoading) loadingPlace.begin(ms, player.positionMs, "a seek while it loaded")
        lastSeenMs = null
    }

    suspend fun lookForASkip(): Long? {
        if (!mayLookForASkip() || !lock.tryLock()) return null
        return try {
            if (mayLookForASkip()) skipIfInsideASegment() else null
        } finally {
            lock.unlock()
        }
    }

    private fun mayLookForASkip(): Boolean = playing && !starting && resolving == null && pending == null && !isLive()

    private suspend fun skipIfInsideASegment(): Long? {
        val entry = queue.current ?: return null
        val at = playerPlace()
        if (at == null || loadingPlace.isLoading || player.outOfTouch) return null
        val length = listOfNotNull(player.durationMs, entry.item.item.duration?.inWholeMilliseconds).maxOrNull()
        val skip = skips.judge(entry.itemId(), at, length) as? SegmentSkip.Seek ?: return at
        if (skip.endsItem) {
            endedLocked(failed = false, there = true)
        } else {
            seekTo(skip.toMs)
            save()
        }
        return skip.toMs
    }

    private suspend fun pausePlaying() {
        cancelPending("paused")
        val looking = resolving
        if (looking != null) {
            indexOfItem(looking.itemId, queue.currentIndex)?.let { queue = queue.copy(currentIndex = it) }
            finish("paused while ${looking.itemId} was being looked up", report = false, keepPlace = false)
            return
        }
        supersedeStart("paused")
        if (!playing) return
        reportProgress(finished = false)
        captureThePlace()
        pauses.asked()
        player.pause(true)
        playing = false
        advancingWhilePausedLogged = false
    }

    suspend fun deviceSays(playingThere: Boolean) {
        pauses.told(playingThere)
        lock.withLock { followTheDevice("it said so") }
    }

    private fun settledOnAnItem(): Boolean = holdsItem() && !starting && resolving == null && pending == null

    private suspend fun followTheDevice(how: String) {
        if (!settledOnAnItem()) return
        val item = queue.current?.itemId()
        val place = playerPlace()
        if (loadingPlace.isLoading) return
        if (item != null && player.playsNow == true) startTimes.saysItPlays(item)
        when (val verdict = pauses.judge(player.playsNow, playing)) {
            PauseVerdict.Agrees -> Unit
            is PauseVerdict.Wait -> pauseWaits.log(
                "device",
                "$item ${player.playsNow} $playing",
                "dewidebug ${target.id}: the device says playing=${player.playsNow} and the deck " +
                    "playing=$playing for $item; not followed yet: ${verdict.why}",
            )
            is PauseVerdict.Follow -> follow(verdict.playing, "$item at ${place ?: placeMs}ms, $how")
        }
    }

    private suspend fun follow(playingThere: Boolean, what: String) {
        Diag.log(
            "targets",
            "${target.id}: ${if (playingThere) "resumed" else "paused"} on the device itself, so the deck follows " +
                "[$what; the deck believed playing=$playing]",
        )
        if (!playingThere) {
            reportProgress(finished = false)
            captureThePlace()
        }
        playing = playingThere
        if (playingThere) queue.current?.let { startPlaces.wentOn(it.itemId(), placeMs) }
        advancingWhilePausedLogged = false
        lastSeenMs = null
        movedAtMs = clock()
        if (problem?.trouble?.kind == TroubleKind.STALLED) problem = null
        save()
    }

    /** What is wrong with the switch off, if anything, stays told. */
    private suspend fun staysOff(control: TargetControl): TargetState {
        Diag.log("targets", "${target.id}: switched off while ${control.action} was linking, so nothing starts")
        link.release()
        return state()
    }

    private suspend fun switchedOff() {
        if (!link.canSwitchOff) {
            Diag.warn("targets", "${target.id}: switch off asked, but Totum has no way to switch it off")
            problem = switchOffProblem(OffAnswer.NO_WAY)
            return
        }
        if (playing || destination != null) {
            problem = null
            finish("it was switched off from the phone")
        }
        cancelPending("it was switched off from the phone")
        supersedeStart("it was switched off from the phone")
        powerOff()
    }

    private suspend fun switchedOffBySleep() {
        if (!link.canSwitchOff) {
            Diag.warn("targets", "${target.id}: the sleep timer wanted it switched off, but Totum cannot")
            return
        }
        if (playing || destination != null) finish("the sleep timer switched it off")
        powerOff()
        save()
    }

    private suspend fun stoppedBySleep() {
        Diag.log("targets", "${target.id}: the sleep timer ended, stopping and handing the target back")
        if (playing || destination != null) finish("the sleep timer stopped it")
        save()
    }

    private suspend fun powerOff() {
        val answer = link.switchOff()
        problem = switchOffProblem(answer)
        offSinceTheLastConnect = true
        Diag.log("targets", "${target.id}: switch off answered $answer")
    }

    /** Asked for, whatever came of it. A start that was already linking then does not go on. */
    @Volatile private var offSinceTheLastConnect = false

    /** Not shown any more once the device is known to be asleep. */
    private var notSwitchedOff: Problem? = null

    private fun switchOffProblem(answer: OffAnswer): Problem? {
        val words = when (answer) {
            OffAnswer.Off -> null
            OffAnswer.Asked -> "⚠️ ${target.label} was asked to switch off, but it does not say whether it is off"
            is OffAnswer.Failed -> "❌ ${target.label} didn't switch off: ${answer.why}"
        }
        notSwitchedOff = words?.let {
            TroubleWords.problem(target.label, TargetTrouble(TroubleKind.WONT_WAKE, reason = it))
        }
        return notSwitchedOff
    }

    private suspend fun armSleep(ask: TargetSleepAsk) {
        if (ask.onlySwitchOff) {
            sleep.switchOffWhenItEnds(ask.switchOff)
            return
        }
        when (ask.kind) {
            SleepKind.OFF -> sleep.release("cancelled from the phone")
            SleepKind.AFTER_TIME -> if (ask.seconds > 0) {
                sleep.arm(ask)
            } else {
                Diag.warn("targets", "${target.id}: a sleep timer of ${ask.seconds}s is not a timer, ignored")
            }
            SleepKind.AFTER_ITEMS -> {
                val current = queue.current?.itemId()
                if (current == null || current !in ask.itemIds) {
                    Diag.warn(
                        "targets",
                        "${target.id}: sleep after ${ask.itemIds.size} item(s) refused, ${current ?: "nothing"} " +
                            "is playing and it is not among them; the phone's list is out of date",
                    )
                    throw StaleEdit(state())
                }
                sleep.arm(ask)
            }
        }
    }

    private fun indexOf(control: TargetControl): Int? {
        val wanted = control.itemId ?: return control.index
        val ids = queue.entries.map { it.item.item.id.value }
        val candidates = ids.indices.filter { ids[it] == wanted }
        val asked = control.index
        val chosen = asked?.takeIf { it in candidates }
            ?: candidates.minByOrNull { abs(it - (asked ?: queue.currentIndex.coerceAtLeast(0))) }
        if (chosen == null) {
            Diag.warn(
                "targets",
                "${target.id}: ${control.action} of $wanted at ${control.index} refused: it is not in the queue " +
                    "(${ids.size} item(s)); the phone's list is out of date",
            )
            throw StaleEdit(state())
        }
        if (chosen != asked) {
            Diag.warn(
                "targets",
                "${target.id}: ${control.action} of $wanted was asked at index $asked but it is at $chosen now; " +
                    "acting on $chosen",
            )
        }
        return chosen
    }

    suspend fun ended(failed: Boolean) {
        if (lock.withLock { audioRetryDue(failed) }) {
            reachingFirst(needsLink = true, because = "retrying the start after the audio output failed") {
                startGuarded(queue.currentIndex, StartAsk.SameAgain(placeMs), "the retry after the audio output failed")
            }
            return
        }
        val ranOutAt = lock.withLock { whereItsAddressRanOut(failed) }
        if (ranOutAt != null) {
            reachingFirst(needsLink = true, because = "asking for a new address") {
                startGuarded(queue.currentIndex, StartAsk.SameAgain(ranOutAt), "its address had run out")
            }
            return
        }
        val there = !playing || looked("the player ending") != LinkPresence.Gone
        reachingFirst(needsLink = false, because = "the player ending") { endedLocked(failed, there) }
    }

    /** The place to go on from with a new address, or null when that is not what is wrong. */
    private fun whereItsAddressRanOut(failed: Boolean): Long? {
        val item = queue.current?.item ?: return null
        val wasOn = playing && resolving == null && pending == null
        if (!failed || !wasOn) return null
        if (!player.addressRanOut) return null
        val itemId = item.item.id.value
        val place = playerPlace() ?: lastReadOf(itemId) ?: placeMs
        val due = freshAddress.isDue(itemId)
        Diag.warn(
            "targets",
            "dewidebug ${target.id}: the address of $itemId had run out at ${place}ms; " +
                if (due) "a new one is asked for" else "a new one was asked for already, so it failed",
        )
        if (!due) return null
        sounds.forgetAddressOf(item)
        return place
    }

    private fun audioRetryDue(failed: Boolean): Boolean {
        if (!failed || !playing || !player.audioOutputFailed) return false
        val itemId = queue.current?.itemId() ?: return false
        val playedMs = clock() - startedAtMs
        val sinceRetryMs = clock() - audioRetriedAtMs
        val why = when {
            playedMs > AUDIO_RETRY_WITHIN_MS -> "it had played ${playedMs}ms, so it is a link that dropped, not a start"
            audioRetriedItem == itemId && sinceRetryMs < AUDIO_RETRY_COOLDOWN_MS ->
                "it was already retried ${sinceRetryMs}ms ago and failed again"
            else -> null
        }
        if (why != null) {
            Diag.warn(
                "targets",
                "dewidebug ${target.id}: the player could not open its audio output, NOT retrying: $why",
            )
            return false
        }
        audioRetriedItem = itemId
        audioRetriedAtMs = clock()
        Diag.warn(
            "targets",
            "dewidebug ${target.id}: the player could not open its audio output ${playedMs}ms after starting " +
                "$itemId at ${placeMs}ms [link=${link.javaClass.simpleName} held=${destination ?: "no"}]; " +
                "checking the link and starting it once more",
        )
        return true
    }

    private fun lengthNow(): Long? = queue.current?.takeUnless { isLive() }?.let(::lengthOf)

    private fun lastReadOf(itemId: String): Long? = lastPlayerRead?.takeIf { it.itemId == itemId }?.placeMs

    private fun noteWhereItBrokeOff() {
        val item = queue.current?.item ?: return
        val remembered = lastReadOf(item.item.id.value)
        val place = heardPlace() ?: remembered ?: placeMs
        val heard = player.soundCutShort || remembered != null
        if (player.soundCutShort) tries.played()
        brokenOff.brokeOff(SoundBreak(item, place, lengthNow(), isLive(), heard, player.sourceUnreachable))
        if (heard && !player.sourceUnreachable) notePlace(finished = false)
        startPlaces.holds(item.item.id.value, brokenOff.placeOf(item.item.id.value))
    }

    private fun notePlaceIfPlaying() {
        if (playing && resolving == null) notePlace(finished = false)
    }

    private fun notePlace(finished: Boolean) {
        val current = queue.current?.takeIf { pending == null && resolving == null } ?: return
        val itemId = current.itemId()
        val remembered = lastReadOf(itemId)
        val read = heardPlace() ?: remembered ?: placeMs
        val place = if (finished) maxOf(read, remembered ?: 0) else read
        val entry = provenance.stamp(current.toTargetEntry())
        val sight = PlaceSight(current.item, entry, place, lengthNow(), isLive(), startPlaces.startOf(itemId))
        if (DeckPlaces.keepsItsPlace(sight)) startPlaces.left(itemId, place, sight.lengthMs, finished)
        val phoneId = provenance.phoneOf(itemId) ?: return
        DeckPlaces.reached(target, sight, finished)?.let { places?.reached(phoneId, it) }
    }

    private fun endIsIgnored(failed: Boolean): Boolean {
        val looking = resolving
        if (looking != null) {
            Diag.log(
                "targets",
                "dewidebug ${target.id}: an end (failed=$failed) arrived while ${looking.itemId} is being looked up, " +
                    "so it is the old item's again and is ignored [playing=$playing at=${queue.currentIndex}]",
            )
            return true
        }
        val waiting = pending
        if (waiting != null) {
            Diag.log(
                "targets",
                "dewidebug ${target.id}: an end (failed=$failed) arrived while the start of ${waiting.itemId} is " +
                    "waiting, so it is the old item's and is ignored; the waiting start plays " +
                    "[playing=$playing at=${queue.currentIndex}]",
            )
            return true
        }
        if (playing) return false
        val item = queue.current?.itemId()
        if (!holdsItem()) {
            Diag.log(
                "targets",
                "dewidebug ${target.id}: an end with nothing loaded on the target, ignored as stale " +
                    "(failed=$failed) [playing=false item=$item linked=${destination != null}]",
            )
            return true
        }
        val remembered = lastPlayerRead?.takeIf { it.itemId == item }?.placeMs
        val lastPlace = player.positionMs?.takeIf { it > 0 } ?: remembered ?: placeMs
        val length = lengthNow()
        val nearlyFinished = length != null && isNearlyFinished(lastPlace, length)
        val inputs = "[playing=false linked=true failed=$failed lastPlace=${lastPlace}ms length=${length}ms " +
            "nearlyFinished=$nearlyFinished playerNow=${player.positionMs}ms remembered=${remembered}ms " +
            "heldPlace=${placeMs}ms]"
        if (!failed && nearlyFinished) {
            Diag.log(
                "targets",
                "dewidebug ${target.id}: the player ended $item at its end while the deck believed it paused, so it " +
                    "was resumed on the device itself; counting it as finished $inputs",
            )
            return false
        }
        if (failed) {
            sending.failed(player.failure)
            problem = couldNotPlay()
        }
        Diag.warn(
            "targets",
            "dewidebug ${target.id}: the player ended $item while the deck believed it paused, but it was not at " +
                "the end of the item or it failed, so it is not finished and nothing advances; the deck stays " +
                "paused with the item held $inputs",
        )
        return true
    }

    private fun couldNotPlay(): Problem =
        TroubleWords.problem(
            target.label,
            TargetTrouble(
                TroubleKind.COULD_NOT_PLAY,
                queue.current?.itemId(),
                player.failure ?: "the player stopped with an error",
            ),
            queue.current?.item?.item?.title,
        )

    private suspend fun endedLocked(failed: Boolean, there: Boolean) {
        if (endIsIgnored(failed)) return
        if (!there) {
            lostLocked("the player ended (failed=$failed) and the link no longer has the target")
            return
        }
        val title = queue.current?.item?.item?.title
        val playedMs = clock() - startedAtMs
        val loops = queue.current?.item?.item?.id?.value?.let(provenance::loops) == true
        val next = repeat.nextAfterEnd(
            queue.currentIndex,
            queue.entries.size,
            failed,
            playedMs >= MIN_REPEAT_PLAY_MS,
            entryLoops = loops,
        )
        val tooSoon = !failed && playedMs < MIN_REPEAT_PLAY_MS && (repeat != RepeatMode.OFF || loops)
        Diag.log(
            "targets",
            "${target.id}: $title ${if (failed) "failed" else "finished"} after ${playedMs}ms; repeat=$repeat " +
                "entryLoops=$loops, " +
                "going to ${next.takeIf { it < queue.entries.size }?.let { "item $it" } ?: "the end"}" +
                if (tooSoon) " (too soon after starting to repeat)" else "",
        )
        if (failed) {
            sending.failed(player.failure)
            problem = couldNotPlay()
            noteWhereItBrokeOff()
        } else {
            problem = null
            tries.played()
            reportProgress(finished = true)
        }
        if (stoppedForGood(failed, next, title)) return
        startGuarded(next, StartAsk.ItsPlace, "the item that ended was followed by this one")
    }

    private suspend fun stoppedForGood(failed: Boolean, next: Int, title: String?): Boolean =
        stoppedAfterUnreachable(failed && player.sourceUnreachable, next, title) ||
            stoppedBySleepTimer(next, title, failed) ||
            endedTheTreat(next, title) ||
            waitsAtTheFailure(failed && !player.sourceUnreachable, next, title)

    private suspend fun waitsAtTheFailure(failed: Boolean, next: Int, title: String?): Boolean {
        if (!failed) return false
        val mayMoveOn = tries.failedAndMayMoveOn()
        val waits = !mayMoveOn && next in queue.entries.indices
        Diag.log(
            "targets",
            "dewidebug ${target.id}: $title would not play there -> " +
                (if (waits) "it waits here, because it is the device" else "the queue goes on") +
                " [$tries next=$next of ${queue.entries.size} reason=${player.failure}]",
        )
        if (waits) finish("it waits at $title, which would not play there", report = false, atAFailure = true)
        return waits
    }

    private suspend fun stoppedAfterUnreachable(unreachable: Boolean, next: Int, title: String?): Boolean {
        val itemId = queue.current?.itemId()
        if (!unreachable) {
            if (unreachableInARow > 0) {
                Diag.log(
                    "targets",
                    "dewidebug ${target.id}: $title ended without being unreachable, so the run of " +
                        "$unreachableInARow unreachable item(s) in a row is over [item=$itemId]",
                )
            }
            unreachableInARow = 0
            return false
        }
        unreachableInARow++
        val hasNext = next in queue.entries.indices
        Diag.warn(
            "targets",
            "dewidebug ${target.id}: $title ($itemId) could not be reached, $unreachableInARow in a row; the deck " +
                "stops at $UNREACHABLE_BRAKE_AFTER [next=$next of ${queue.entries.size} hasNext=$hasNext " +
                "reason=${player.failure}]",
        )
        if (unreachableInARow < UNREACHABLE_BRAKE_AFTER || !hasNext) return false
        problem = null
        stoppedNotice = "⚠️ Stopped after $UNREACHABLE_BRAKE_AFTER items in a row could not be reached"
        finish("stopped after $unreachableInARow items in a row could not be reached", report = false)
        Diag.warn(
            "targets",
            "dewidebug ${target.id}: stopped, the place stays on $title ($itemId) at ${queue.currentIndex}; " +
                "${queue.entries.size - next} item(s) from $next on were not tried; playing anything starts the " +
                "count again",
        )
        return true
    }

    private fun playingAgain(why: String) {
        if (unreachableInARow == 0 && stoppedNotice == null) return
        Diag.log(
            "targets",
            "dewidebug ${target.id}: $why, so the run of $unreachableInARow unreachable item(s) in a row " +
                "starts again and the stop notice (${stoppedNotice ?: "none showing"}) is cleared",
        )
        unreachableInARow = 0
        stoppedNotice = null
    }

    private suspend fun endedTheTreat(next: Int, title: String?): Boolean {
        if (next in queue.entries.indices) return false
        val switchOff = sleep.takeTreat() ?: return false
        finish("the treat's last item ended before its timer: $title", report = false, keepPlace = false, ranOut = true)
        val off = switchOff && link.canSwitchOff
        Diag.log("targets", "${target.id}: the treat ended with its film; switch off asked=$switchOff doing it=$off")
        if (off) powerOff()
        return true
    }

    private suspend fun stoppedBySleepTimer(next: Int, title: String?, failed: Boolean): Boolean {
        val itemId = queue.current?.itemId()?.takeIf(sleep::endsWith) ?: return false
        val switchOff = sleep.switchesOff()
        val movesOn = !failed && next in queue.entries.indices
        val outcome = if (failed) {
            "FAILED, so the failed item stays the place (Play tries it again) [next would have been $next]"
        } else {
            "finished, so the place moves on to ${if (movesOn) next else "nothing (the queue ran out)"}"
        }
        Diag.log(
            "targets",
            "dewidebug ${target.id}: the sleep timer stopped the deck after \"$title\" ($itemId) which $outcome " +
                "[switchOff=$switchOff]",
        )
        if (movesOn) queue = queue.copy(currentIndex = next)
        finish(
            "the sleep timer stopped it after $title",
            report = false,
            keepPlace = false,
            ranOut = !failed && next !in queue.entries.indices,
        )
        if (switchOff && link.canSwitchOff) powerOff()
        return true
    }

    private fun clearReachProblem() {
        val stale = problem?.takeIf { it.trouble.kind in REACH_TROUBLES } ?: return
        problem = null
        Diag.log(
            "targets",
            "${target.id}: it is playing, so the earlier ${stale.trouble.kind} problem is cleared (\"${stale.text}\")",
        )
    }

    private fun unreachableProblem(): Problem =
        TroubleWords.problem(
            target.label,
            link.unreachable ?: TargetTrouble(TroubleKind.NOT_CONNECTED),
            kind = target.kind,
        )

    private suspend fun woken() {
        if (destination != null) {
            Diag.log("targets", "${target.id}: wake asked, but it is already linked")
            return
        }
        val reached = reachedAhead
        if (reached == null && link.unreachable == null && link.power == TargetPower.ON) {
            problem = null
            Diag.log(
                "targets",
                "dewidebug ${target.id}: woken: the power layer answered (power=ON), and no play link is open " +
                    "until something is queued [linked=false queue=${queue.entries.size} item(s)]",
            )
            return
        }
        if (reached == null) {
            problem = unreachableProblem()
            Diag.warn("targets", "${target.id}: wake asked, ${problem?.text}")
            return
        }
        problem = null
        link.release()
        Diag.log("targets", "${target.id}: woken and reachable at $reached; nothing queued to play")
    }

    private fun changeCaptions(ask: CaptionsAsk) {
        val next = if (ask.on) {
            CaptionChoice(on = true, language = ask.language ?: captionChoice.language)
        } else {
            captionChoice.copy(on = false)
        }
        Diag.log(
            "targets",
            "${target.id}: captions ${if (captionChoice.on) captionChoice.language else "off"} -> " +
                "${if (next.on) next.language else "off"} from the phone, playing=$playing " +
                "offered=${player.captionsOffered}",
        )
        captionChoice = next
        player.showCaptions(next.languageOrNull)
    }

    private fun setRepeat(wanted: RepeatMode) {
        if (!wanted.onATarget) {
            Diag.warn("targets", "${target.id}: repeat $wanted is not offered on a target yet, keeping $repeat")
            return
        }
        Diag.log("targets", "${target.id}: repeat $repeat -> $wanted")
        repeat = wanted
    }

    private suspend fun heldLinkIsGone(because: String): Boolean {
        if (!link.checkedWhileHeld) return false
        if (looked(because) != LinkPresence.Gone) return false
        lock.withLock {
            supersedeStart("the link it held is gone")
            captureThePlace()
            notePlaceIfPlaying()
            Diag.warn(
                "targets",
                "dewidebug ${target.id}: before $because the link it holds ($destination) is GONE (no sink) " +
                    "[playing=$playing place=${placeMs}ms]; stopping the player and linking again",
            )
            loadingPlace.clear("the link it held is gone")
            forgetSeekAsked("the link it held is gone")
            player.stop()
            playing = false
            destination = null
        }
        return true
    }

    private suspend fun looked(because: String): LinkPresence {
        val seen = link.presence()
        when (seen) {
            LinkPresence.Present -> if (link.checkedWhileHeld) {
                Diag.log("targets", "${target.id}: before $because the link it holds was checked and is still there")
            }
            is LinkPresence.Unknown -> Diag.warn(
                "targets",
                "dewidebug ${target.id}: before $because it could not be told whether the link it holds is still " +
                    "there (${seen.why}); not treating that as gone, carrying on with the link it holds",
            )
            LinkPresence.Gone -> Unit
        }
        return seen
    }

    private suspend fun <T> reachingFirst(needsLink: Boolean, because: String, block: suspend () -> T): T {
        val held = lock.withLock { destination != null }
        val linked = held && !(needsLink && heldLinkIsGone(because))
        val began = clock()
        val connects = !linked && needsLink
        if (connects) {
            offSinceTheLastConnect = false
            sending.connects()
        }
        val ahead = if (connects) link.connect() else null
        if (connects) sending.connected(ahead != null)
        val connectedFor = clock() - began
        if (!linked && needsLink && ahead != null) volumeControl?.refresh()
        return lock.withLock {
            reachedAhead = ahead
            val waitedForIt = !linked && needsLink
            startTimes.linked(if (waitedForIt) connectedFor else 0, if (waitedForIt) link.sinkWaitMs else 0)
            try {
                block()
            } finally {
                reachedAhead = null
            }
        }
    }

    fun relabel(now: Target) {
        if (now.label == target.label) return
        Diag.log("targets", "${target.id}: now called \"${now.label}\" (was \"${target.label}\")")
        target = now
        sending.calledNow(now.label)
    }

    suspend fun keepAwake() {
        link.look()
        val checked = keeper?.beat(playing) ?: return
        if (checked && keeper.state == KeepAwake.KEPT) volumeControl?.refresh()
    }

    suspend fun tick() {
        if (!playing) return
        volumeControl?.refresh()
        lock.withLock {
            if (playing && resolving == null && !player.outOfTouch) {
                reportProgress(finished = false)
                captureThePlace()
                save()
                logLink()
            }
        }
    }

    private fun logLink() {
        val report = player.linkReport() ?: return
        Diag.log(
            "targets",
            "dewidebug ${target.id}: link $report; keep-awake reconnects ${keeper?.reconnectsDone ?: "n/a"} done " +
                "and ${keeper?.reconnectsFailed ?: "n/a"} failed, connection drops while playing: $drops",
        )
    }

    suspend fun watch() {
        if (lock.isLocked || resolving != null) return
        val probe = probeHeldLink()
        if (!lock.tryLock()) return
        try {
            if (resolving == null && heldLinkStillThereLocked(probe)) {
                followTheDevice("seen by the watch")
                watchLocked()
                dwellLocked()
            }
        } finally {
            lock.unlock()
        }
    }

    private suspend fun probeHeldLink(): HeldProbe? {
        if (!link.checkedWhileHeld || !playing || starting) return null
        val startedAt = startedAtMs
        return HeldProbe(link.presence(), startedAt)
    }

    private suspend fun heldLinkStillThereLocked(probe: HeldProbe?): Boolean {
        if (!link.checkedWhileHeld || !playing || starting) {
            linkMisses = 0
            linkUnknowns = 0
            return true
        }
        if (probe == null || probe.startedAtMs != startedAtMs) {
            Diag.log(
                "targets",
                "${target.id}: the look at the link's sink ${if (probe == null) "was not taken" else "is stale"} " +
                    "(the item was restarted or started playing meanwhile), so it counts for nothing",
            )
            return true
        }
        return when (val seen = probe.presence) {
            LinkPresence.Present -> sinkStillThere()
            is LinkPresence.Unknown -> sinkUnknown(seen.why)
            LinkPresence.Gone -> sinkMissing()
        }
    }

    private fun sinkStillThere(): Boolean {
        if (linkMisses > 0) {
            Diag.log("targets", "${target.id}: the link's sink is back after $linkMisses missing look(s)")
        }
        if (linkUnknowns > 0) {
            Diag.log(
                "targets",
                "${target.id}: the link's sink can be read again after $linkUnknowns unreadable look(s)",
            )
        }
        linkMisses = 0
        linkUnknowns = 0
        return true
    }

    private fun sinkUnknown(why: String): Boolean {
        linkUnknowns++
        unknownLooks.log(
            target.id,
            why,
            "dewidebug ${target.id}: playing, but the link's sink could not be read ($why) [unreadable looks " +
                "since the last good one=$linkUnknowns, missing looks in a row kept at $linkMisses, " +
                "position=${player.positionMs}ms]; not treating it as gone",
        )
        return true
    }

    private suspend fun sinkMissing(): Boolean {
        linkMisses++
        Diag.warn(
            "targets",
            "dewidebug ${target.id}: playing, but the link's sink is not there [missing looks in a row=$linkMisses " +
                "of $LINK_MISSES_TO_LOSE position=${player.positionMs}ms]",
        )
        if (linkMisses < LINK_MISSES_TO_LOSE) return true
        lostLocked("the speaker's sink has been missing for $linkMisses looks in a row while it was playing")
        return false
    }

    private suspend fun dwellLocked() {
        if (!playing || starting) return
        val entry = queue.current ?: return
        if (!entry.item.isStill) return
        val shownMs = clock() - startedAtMs
        val hasNext = queue.currentIndex + 1 in queue.entries.indices
        if (!hasNext) {
            if (!stillTold) {
                stillTold = true
                Diag.log(
                    "targets",
                    "dewidebug ${target.id}: ${entry.item.item.title} is the last photo, so it stays up until " +
                        "Stop [shownMs=$shownMs]",
                )
            }
            return
        }
        if (shownMs < StillPictures.DWELL_MS) return
        Diag.log(
            "targets",
            "dewidebug ${target.id}: ${entry.item.item.title} has been up ${shownMs}ms (dwell " +
                "${StillPictures.DWELL_MS}ms) and another item is queued, moving on",
        )
        endedLocked(false, true)
    }

    private fun watchLocked() {
        if (!playing || starting || queue.current?.item?.isStill == true) {
            lastSeenMs = null
            pictureJudge.reset()
            return
        }
        val position = player.positionMs
        val now = clock()
        captureThePlace()
        askAboutThePicture(now, position)
        if (pictureJudge.isStarting) {
            lastSeenMs = position
            movedAtMs = now
            return
        }
        if (position == null || position != lastSeenMs) {
            lastSeenMs = position
            movedAtMs = now
            if (problem?.trouble?.kind == TroubleKind.STALLED) {
                Diag.log("targets", "${target.id}: moving again at ${position}ms, the stall is over")
                problem = null
            }
            return
        }
        if (now - movedAtMs >= STALL_MS && problem == null) {
            val entry = queue.current
            val trouble = TargetTrouble(TroubleKind.STALLED, entry?.itemId())
            problem = TroubleWords.problem(target.label, trouble, entry?.item?.item?.title)
            Diag.warn(
                "targets",
                "${target.id}: no progress for ${now - movedAtMs}ms while playing ${entry?.item?.item?.title} " +
                    "(stuck at ${position}ms)",
            )
        }
    }

    private fun askAboutThePicture(now: Long, position: Long?) {
        val verdict = pictureJudge.judge(
            PictureStallJudge.Sample(
                atMs = now,
                playing = true,
                buffering = false,
                positionMs = position,
                hasVideo = showsPicture,
            ),
        )
        if (verdict.kind != lastPictureKind) {
            lastPictureKind = verdict.kind
            Diag.log(
                "targets",
                "dewidebug ${target.id}: picture judge says ${verdict.kind} (${verdict.why}) " +
                    "[positionMs=${position ?: "unreadable"} hasPicture=$showsPicture]",
            )
        }
        if (!verdict.stepDown) return
        val from = positionNow()
        val note = sending.sendsAgain { player.stepPictureDown(from) }
        pictureJudge.handled(stepped = note != null)
        Diag.warn(
            "targets",
            "${target.id}: ${if (note != null) "stepped the picture down: $note" else "no lower picture to send"} " +
                "after ${verdict.idleMs}ms with the position stuck at ${position}ms",
        )
        if (note != null) {
            pictureJudge.loaded(clock(), from)
            pauses.loaded()
            loadingPlace.begin(from, player.positionMs, "the picture was stepped down")
            startTimes.loadedAgain(from)
            lastSeenMs = null
            movedAtMs = clock()
        }
    }

    private fun forgetSeekAsked(why: String) {
        val asked = lastSeekAskedMs ?: return
        lastSeekAskedMs = null
        Diag.log(
            "targets",
            "dewidebug ${target.id}: the seek to ${asked}ms is no longer the last one asked ($why), so a late " +
                "refusal of it leaves the place alone",
        )
    }

    suspend fun seekRefused(positionMs: Long, why: String): Unit = lock.withLock {
        if (positionMs != lastSeekAskedMs) {
            Diag.log(
                "targets",
                "dewidebug ${target.id}: the receiver did not take a seek to ${positionMs}ms ($why), but the last " +
                    "seek asked was to ${lastSeekAskedMs ?: "nothing"}ms; an older one, so the place is left alone",
            )
            return@withLock
        }
        lastSeekAskedMs = null
        val wasLoading = loadingPlace.isLoading
        val receiverMs = player.positionMs
        loadingPlace.clear("the receiver did not take the seek to ${positionMs}ms")
        forgetPlayerRead("a seek the receiver did not take")
        Diag.warn(
            "targets",
            "dewidebug ${target.id}: the receiver did not take the seek to ${positionMs}ms ($why); the place " +
                "follows what the receiver reports again [heldPlace=${placeMs}ms receiverSays=" +
                "${receiverMs ?: "unreadable"}ms wasLoading=$wasLoading]",
        )
        if (receiverMs != null) placeMs = receiverMs
    }

    suspend fun lost(reason: String) = lock.withLock { lostLocked(reason) }

    /** For good: what plays stops, its timer goes, nothing starts any more, and nothing is saved from now on. */
    suspend fun close(reason: String) {
        closed = true
        lock.withLock {
            lostLocked(reason)
            sleep.release(reason)
        }
    }

    private suspend fun lostLocked(reason: String) {
        cancelPending("connection lost: $reason")
        supersedeStart("connection lost: $reason")
        if (!playing && destination == null) {
            Diag.log("targets", "${target.id}: connection lost ($reason) with nothing playing, ignored")
            return
        }
        val entry = queue.current
        captureThePlace()
        notePlaceIfPlaying()
        Diag.warn(
            "targets",
            "${target.id}: connection lost ($reason) while ${if (playing) "playing" else "linked"} " +
                "${entry?.item?.item?.title}; stopping and keeping the place at ${placeMs}ms",
        )
        drops++
        skips.end()
        startTimes.end()
        captions.end()
        linkMisses = 0
        linkUnknowns = 0
        playing = false
        starting = false
        problem = TroubleWords.problem(
            target.label,
            TargetTrouble(TroubleWords.lostWhilePlaying(target.kind), entry?.itemId()),
            entry?.item?.item?.title,
            target.kind,
        )
        loadingPlace.clear("connection lost: $reason")
        forgetSeekAsked("connection lost: $reason")
        player.stop()
        destination = null
        sleep.release("connection lost: $reason")
        save()
    }

    suspend fun saveForShutdown(why: String) {
        val held = withTimeoutOrNull(SHUTDOWN_LOCK_MS) {
            lock.lock()
            true
        } ?: false
        try {
            if (queue.current != null) captureThePlace()
            notePlaceIfPlaying()
            Diag.log(
                "targets",
                "dewidebug ${target.id}: saving for shutdown ($why) at ${placeMs}ms " +
                    "[item=${queue.current?.itemId()} playing=$playing " +
                    "lock=${if (held) "held" else "busy, saving anyway"}]",
            )
            save()
        } finally {
            if (held) lock.unlock()
        }
    }

    private fun captureThePlace() {
        val current = queue.current ?: return
        if (isLive() || current.item.item.contentKind == MediaContentKind.LIVE) return
        heardPlace()?.let { placeMs = it }
    }

    private fun forgetPlace() {
        placeMs = 0
        forgetPlayerRead("the place was forgotten")
        loadingPlace.clear("the place was forgotten")
        forgetSeekAsked("the place was forgotten")
    }

    private suspend fun moveTo(index: Int) {
        cancelPending("moved to item $index")
        problem = null
        if (playing && resolving == null) reportProgress(finished = false)
        supersedeStart("a move to item $index")
        forgetPlace()
        val again = queue.current?.itemId()?.takeIf { it == queue.entries.getOrNull(index)?.itemId() }
        val brokeOffThere = again != null && brokenOff.placeOf(again) != null
        if (again != null && startPlaces.onItem == again && !brokeOffThere) startPlaces.holds(again, null)
        startGuarded(index, StartAsk.ItsPlace, "a move to item $index")
    }

    private fun holdsItem(): Boolean = queue.current != null && destination != null

    private suspend fun resume() {
        if (playing) return
        if (pending != null) {
            Diag.log("targets", "${target.id}: play asked while a start is waiting for the link; that start plays it")
            return
        }
        val held = holdsItem()
        if (held && sound == loadedSound) {
            pauses.asked()
            player.pause(false)
            playing = true
            queue.current?.let { startPlaces.wentOn(it.itemId(), placeMs) }
            lastSeenMs = null
            return
        }
        val index = if (held) queue.currentIndex else placeToStartFrom()
        val live = queue.entries.getOrNull(index)?.item?.item?.contentKind == MediaContentKind.LIVE
        val why = if (held) "the sound changed while it was paused" else "a play from the saved place"
        Diag.log(
            "targets",
            "dewidebug ${target.id}: play restarts item $index at ${if (live) "the live edge" else "${placeMs}ms"} " +
                "($why) [held=$held sound=$sound loadedSound=$loadedSound place=${queue.placeHow} " +
                "queue=${queue.entries.size} item(s)]",
        )
        val ask = if (queue.current == null) StartAsk.ItsPlace else StartAsk.GoesOn(if (live) 0 else placeMs)
        startGuarded(index, ask, why)
    }

    private fun placeToStartFrom(): Int =
        if (queue.currentIndex >= 0) queue.place else (queue.place + 1).coerceAtLeast(0)

    private suspend fun changeSound(wanted: SoundSettings) {
        if (wanted == sound) return
        val pictureChanged = wanted.audioOnly != sound.audioOnly
        val where = if (player.outOfTouch) keptPlace() else positionNow()
        sound = wanted
        Diag.log(
            "targets",
            "${target.id}: sound -> $wanted, current item ${if (playing) "restarts at ${where}ms" else "unchanged"}"
        )
        val inFlight = resolving
        if (inFlight != null) {
            if (pictureChanged) {
                Diag.log(
                    "targets",
                    "dewidebug ${target.id}: audioOnly -> ${wanted.audioOnly} while ${inFlight.itemId} was being " +
                        "looked up; restarting with picture=${!wanted.audioOnly}",
                )
                val at = indexOfItem(inFlight.itemId, queue.currentIndex) ?: queue.currentIndex
                supersedeStart("audio-only changed")
                if (at in queue.entries.indices) {
                    startGuarded(at, inFlight.ask, "audio-only changed")
                }
                return
            }
            Diag.log(
                "targets",
                "dewidebug ${target.id}: the sound changed while ${inFlight.itemId} was being looked up; the item " +
                    "about to start takes it, no second start",
            )
            return
        }
        if (playing && queue.current != null) {
            startGuarded(queue.currentIndex, StartAsk.SameAgain(where), "the new sound")
        }
    }

    private suspend fun lookUp(item: PlayableItem, picture: Boolean): Pair<TargetStream?, String?> {
        val refusal = player.refuses(item)
        return if (refusal != null) null to refusal else sounds.streamFor(item, picture) to null
    }

    private suspend fun lookUpWithTheDeckUnlocked(
        item: PlayableItem,
        picture: Boolean,
        ask: StartAsk,
    ): Pair<TargetStream?, String?>? {
        val lookedUpAt = clock()
        val beside = early?.takeIf { it.itemId == item.item.id.value && it.picture == picture }
        early = null
        val mine = Resolving(item.item.id.value, ++startGeneration, lookedUpAt, ask)
        resolving = mine
        Diag.log(
            "targets",
            "dewidebug ${target.id}: looking up ${mine.itemId} with the deck unlocked, so a control is answered " +
                "meanwhile [generation=${mine.generation} beside-the-link=${beside != null} picture=$picture " +
                "playing=$playing at=${queue.currentIndex}]",
        )
        lock.unlock()
        val outcome = try {
            runCatching { beside?.result?.await()?.getOrThrow() ?: lookUp(item, picture) }
        } finally {
            withContext(NonCancellable) { lock.lock() }
        }
        if (resolving === mine) resolving = null
        outcome.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        val doneAt = clock()
        startTimes.lookedUp(tookMs = doneAt - (beside?.beganAtMs ?: lookedUpAt), waitedMs = doneAt - lookedUpAt)
        if (mine.generation != startGeneration) {
            Diag.log(
                "targets",
                "dewidebug ${target.id}: the look-up of ${mine.itemId} came back after ${doneAt - lookedUpAt}ms but " +
                    "was superseded meanwhile (generation ${mine.generation}, now $startGeneration, " +
                    "${if (outcome.isSuccess) "found" else "failed"}); dropped, nothing is played from it",
            )
            return null
        }
        return outcome.getOrThrow()
    }

    private fun supersedeStart(why: String) {
        startGeneration++
        val was = resolving ?: return
        resolving = null
        Diag.log(
            "targets",
            "dewidebug ${target.id}: the look-up of ${was.itemId} is superseded ($why), its result will be dropped",
        )
    }

    private fun indexOfItem(itemId: String, near: Int): Int? {
        val ids = queue.entries.map { it.itemId() }
        return ids.indices.filter { ids[it] == itemId }.minByOrNull { abs(it - near) }
    }

    private fun startPointFor(item: PlayableItem, ask: StartAsk): StartPoint {
        if (item.item.contentKind == MediaContentKind.LIVE) return StartPoint(0L, "the live edge")
        val asked = ask.exactMs
        val broke = brokenOff.placeOf(item.item.id.value)?.takeIf { (asked ?: 0L) in setOf(0L, it) }
        val held = startPlaces.nextOf(item.item.id.value)
        return when {
            broke != null -> StartPoint(broke, "where it broke off, no other place was asked for")
            asked != null -> StartPoint(asked, "the place it was asked for")
            held != null -> StartPoint(held, "the place held for it")
            else -> sounds.takeIf { ask is StartAsk.ByThePhone }?.resumeFor(item)
                ?.let { StartPoint(it, "the account's place, none was asked for") }
                ?: StartPoint(0L, "the start, no place was asked for or known")
        }
    }

    private fun named(item: PlayableItem): String {
        val id = item.item.id.value
        return if (startPlaces.carriedOn(id) == null) item.item.title else id
    }

    private fun passOverForNoStream(item: PlayableItem, picture: Boolean, refusal: String?) {
        val why = refusal ?: sounds.whyNone(item)
        val until = sounds.refusedUntil(item)
        val kind = if (until != null) TroubleKind.YOUTUBE_BACKOFF else TroubleKind.COULD_NOT_PLAY
        problem = TroubleWords.problem(
            target.label,
            TargetTrouble(kind, item.item.id.value, why, until),
            item.item.title,
        )
        Diag.warn(
            "targets",
            "${target.id}: no stream for ${item.item.id.value} (${item.item.title}) " +
                "picture=$picture, passing over: $why",
        )
    }

    private fun holdUnreachable(at: Int, from: StartPoint) {
        queue = queue.copy(currentIndex = at)
        placeMs = from.ms
        problem = unreachableProblem()
        playing = false
        Diag.warn(
            "targets",
            "${target.id}: target unreachable, holding at $at from ${from.ms}ms (${from.from}) before " +
                "looking anything up: ${problem?.text}"
        )
        save()
    }

    private fun whereItWent(itemId: String, at: Int): Int? {
        val now = indexOfItem(itemId, at)
        if (now == null) {
            Diag.log(
                "targets",
                "dewidebug ${target.id}: $itemId left the queue during its look-up; carrying on with whatever now " +
                    "sits at $at [queue=${queue.entries.size} item(s)]",
            )
        } else if (now != at) {
            Diag.log("targets", "dewidebug ${target.id}: $itemId moved from $at to $now during its look-up")
        }
        return now
    }

    private fun connectedTo(reached: String) {
        if (destination == null) tries.newConnection()
        destination = reached
    }

    private fun loadsFrom(startAtMs: Long) {
        placeMs = startAtMs
        movedOn.loadedFrom(startAtMs)
        forgetPlayerRead("a load from ${startAtMs}ms")
        forgetSeekAsked("a load from ${startAtMs}ms")
    }

    private suspend fun startAt(index: Int, asked: StartAsk) {
        var at: Int? = index
        var place = asked
        while (at != null) {
            at = startOrPassOver(at, place)
            place = place.forTheNextItem()
        }
    }

    /** Answers where to go on when the player cannot give the device an item, and null when all is settled. */
    private suspend fun startOrPassOver(index: Int, asked: StartAsk): Int? = try {
        startTheFirstWithAStream(index, asked)
        null
    } catch (e: CannotBeSent) {
        val passed = attemptedIndex ?: index
        val item = queue.entries[passed].item
        passOverForNoStream(item, wantsPicture(item), e.message)
        passed + 1
    }

    private suspend fun startTheFirstWithAStream(index: Int, asked: StartAsk) {
        var at = index
        var place = asked
        while (at in queue.entries.indices) {
            val item = queue.entries[at].item
            val reached = destination ?: reachedAhead
            if (reached == null) return holdUnreachable(at, startPointFor(item, place))
            connectedTo(reached)
            attemptedIndex = at
            val picture = wantsPicture(item)
            val (stream, refusal) = lookUpWithTheDeckUnlocked(item, picture, place) ?: return
            val now = whereItWent(item.item.id.value, at)
            if (now == null || stream == null) {
                if (now != null) passOverForNoStream(item, picture, refusal)
                at = if (now == null) at.coerceAtMost(queue.entries.size) else now + 1
                place = place.forTheNextItem()
                continue
            }
            at = now
            attemptedIndex = at
            val itemSound = sound.copy(skipSilence = item.item.contentKind.skipsSilence(sound.skipSilence))
            queue = queue.copy(currentIndex = at)
            val startPoint = startPointFor(item, place)
            val startAtMs = startPoint.ms
            loadsFrom(startAtMs)
            val playBegan = clock()
            pauses.loaded()
            val request = PlayRequest(
                stream.url,
                reached,
                itemSound,
                startAtMs,
                picture,
                item.item.title,
                stream.cast,
                item.item.id.value,
                item.isStill,
            )
            sending.sends(item, request, player::play)
            stillTold = false
            val loadedInMs = clock() - playBegan
            loadingPlace.begin(startAtMs, player.positionMs, "${item.item.id.value} sent to $reached")
            startTimes.loaded(item.item.id.value, startAtMs, loadedInMs)
            playing = true
            ended = false
            loadedSound = sound
            lastSeenMs = null
            movedAtMs = clock()
            startedAtMs = clock()
            showsPicture = picture
            pictureJudge.loaded(clock(), startAtMs)
            clearReachProblem()
            brokenOff.started(item.item.id.value, startAtMs)
            startPlaces.started(item.item.id.value, startAtMs, place)
            skips.begin(item, isLive())
            captions.begin(item.item.id.value, stream, picture, startAtMs)
            player.showCaptions(captionChoice.languageOrNull)
            Diag.log(
                "targets",
                "${target.id}: playing $at/${queue.entries.size} ${named(item)} on $reached " +
                    "picture=$picture sound=$itemSound (asked for $sound, kind ${item.item.contentKind}) " +
                    "from=${startAtMs}ms (${startPoint.from}) volume=${volumeNow() ?: "unknown"} " +
                    "mode=${volumeControl?.mode ?: "n/a"} (a play never sets it)",
            )
            save()
            queue.entries.getOrNull(at + 1)?.let { lookAhead(it.item) }
            if (sleep.leftItems(item.item.id.value)) {
                Diag.log("targets", "${target.id}: moved off the items the sleep timer waited on, pausing")
                pausePlaying()
                sleep.release("playback moved off the items the timer waited on")
                save()
            }
            return
        }
        finish("reached the end", report = false, keepPlace = false, ranOut = true, atAFailure = true)
    }

    private suspend fun reportProgress(finished: Boolean) {
        notePlace(finished)
        val index = queue.currentIndex
        val entry = state().entries.getOrNull(index) ?: return
        val duration = if (isLive()) null else player.durationMs ?: entry.item.durationMs
        val position = if (finished && duration != null) duration else keptPlace()
        val videoId = TargetReporting.videoIdToReport(entry, signedIn = true)
        Diag.log(
            "targets",
            "${target.id}: progress ${entry.item.itemId} at=${position}ms of=${duration}ms finished=$finished " +
                "youtube=${if (videoId != null) "will report" else TargetReporting.why(entry, signedIn = true)}",
        )
        if (videoId != null) reporter.report(entry, position, duration, finished)
    }

    private suspend fun removeAt(index: Int) {
        val entry = queue.entries.getOrNull(index) ?: return
        edit(QueueEdit.Remove(listOf(entry.itemId())))
    }

    private suspend fun edit(edit: QueueEdit, playingId: String? = null, stopIfCurrent: Boolean = false) {
        val refusal = edit.refusal(playingId, queue)
        if (refusal != null) {
            Diag.warn(
                "targets",
                "dewidebug ${target.id}: ${edit.summary} refused: $refusal; the phone's list is out of date",
            )
            throw StaleEdit(state())
        }
        notePlaceIfPlaying()
        val before = queue
        startPlaces.keepOnly(before.itemIds())
        queue = before.applying(edit, target.id).stampedSince(before, Instant.ofEpochMilli(clock()))
        val revision = revisionOf(shown())
        edits.remember(edit, before, placeMs, revision)
        dropPendingIfGone()
        val next = afterEdit(edit, before, queue, DeckMoment(playing, startComing(), stopIfCurrent))
        Diag.log(
            "targets",
            "dewidebug ${target.id}: ${edit.summary} -> $next [size ${before.entries.size} -> ${queue.entries.size} " +
                "at ${before.currentIndex} -> ${queue.currentIndex} playing=$playing phoneSaw=$playingId " +
                "stopIfCurrent=$stopIfCurrent revision=$revision]",
        )
        settle(next)
    }

    private suspend fun undoEdit(revision: Long?) {
        val was = queue
        val undone = edits.undoing(revision, revisionOf(shown()), was, startComing()) ?: throw StaleEdit(state())
        queue = undone.queue
        undone.placeMs?.let {
            placeMs = it
            ended = false
        }
        dropPendingIfGone()
        settle(afterEdit(null, was, queue, DeckMoment(playing, startComing(), stopIfCurrent = false)))
    }

    private fun startComing(): Boolean = pending != null || resolving != null

    private suspend fun settle(next: AfterEdit) {
        when (next) {
            is AfterEdit.Start -> moveTo(next.index)
            is AfterEdit.MoveOn -> {
                forgetPlace()
                startGuarded(next.index, StartAsk.ItsPlace, "the playing item was removed")
            }
            is AfterEdit.Stop -> {
                forgetPlace()
                finish(next.why, report = false, keepPlace = false)
            }
            AfterEdit.Unload -> {
                forgetPlace()
                unloadRemoved("the paused item was removed")
            }
            is AfterEdit.CarryOn -> Unit
        }
    }

    private suspend fun unloadRemoved(why: String) {
        Diag.log(
            "targets",
            "dewidebug ${target.id}: $why, so the device is emptied and Play starts what followed it " +
                "[place=${queue.placeHow} linked=${destination != null}]",
        )
        finish(why, report = false, keepPlace = false)
    }

    private suspend fun finish(
        why: String,
        report: Boolean = true,
        keepPlace: Boolean = true,
        ranOut: Boolean = false,
        atAFailure: Boolean = false,
    ) {
        cancelPending(why)
        supersedeStart(why)
        ended = ranOut
        val wasLinked = destination != null
        skips.end()
        startTimes.end()
        sending.end(waitsAtAFailure = atAFailure)
        captions.end()
        if (report && playing) reportProgress(finished = false)
        if (keepPlace) captureThePlace() else placeMs = queue.current?.let { heldPlaceOf(it.itemId()) } ?: 0
        loadingPlace.clear("playback stopped: $why")
        forgetSeekAsked("playback stopped: $why")
        player.stop()
        playing = false
        sleep.release("playback stopped: $why")
        if (wasLinked) link.release()
        destination = null
        Diag.log("targets", "${target.id}: $why; target handed back=$wasLinked")
        save()
    }

    private fun heldPlaceOf(itemId: String): Long? = brokenOff.placeOf(itemId) ?: startPlaces.nextOf(itemId)

    private fun save() {
        if (closed) return
        store.save(
            state().copy(
                positionMs = keptPlace(),
                revision = 0,
                playing = false,
                problem = null,
                volume = null,
                volumeMode = null,
                keepAwake = null,
                live = false,
                power = TargetPower.ON,
                switchedOnByHand = false,
                starting = false,
                trouble = null,
                sleep = null,
                startsApp = false,
                canSwitchOff = false,
                powerNote = null,
                alsoWakes = null,
                shownOn = null,
                captions = TargetCaptions(captionChoice.on, captionChoice.language),
                ranOut = ended,
                skips = skips.saved(),
                lastStart = null,
                startsAt = emptyMap(),
                carriedOn = null,
            ),
            target.id,
            DeckExtras(
                brokenOff.saved(),
                provenance.phonesOf(queue.entries.map { it.itemId() }),
                startPlaces.saved(queue.itemIds()),
            ),
        )
    }

    private fun restore() {
        val saved = store.restore(target.id) ?: return
        queue = saved.entries.toSnapshot(saved.at, saved.nextStack)
        if (queue.entries.size < saved.entries.size) {
            Diag.log(
                "targets",
                "dewidebug ${target.id}: ${saved.entries.size - queue.entries.size} saved item(s) left out as " +
                    "unreadable or held twice; the place went from ${saved.at} to ${queue.currentIndex}",
            )
        }
        sound = saved.sound
        repeat = saved.repeat.takeIf { it.onATarget } ?: RepeatMode.OFF
        captionChoice = CaptionChoice(on = saved.captions.on, language = saved.captions.language)
        val extras = store.extras(target.id)
        provenance.restore(saved.entries, extras.phones)
        skips.restore(saved.skips)
        brokenOff.restore(extras.brokenOff)
        startPlaces.restore(extras.startPlaces, queue.current?.itemId())
        startWhereTheyBrokeOff()
        placeMs = saved.positionMs.takeIf { queue.current != null } ?: 0
        val anchored = saved.anchor?.takeIf { id -> queue.currentIndex < 0 && queue.entries.any { it.itemId() == id } }
        if (anchored != null) queue = queue.copy(anchor = MediaItemId(anchored))
        ended = saved.ranOut && queue.current != null
        Diag.log(
            "targets",
            "${target.id}: restored ${queue.entries.size} item(s), paused at ${queue.currentIndex} " +
                "[place=${queue.placeHow} ranOut=$ended]",
        )
    }
}

private const val MAX_VOLUME = 100

private const val MIN_REPEAT_PLAY_MS = 2_000L

private const val STALL_MS = 20_000L

private const val ZERO_READ_LOG_EVERY = 60

private const val SHUTDOWN_LOCK_MS = 3_000L

private const val LINK_MISSES_TO_LOSE = 2

private const val AUDIO_RETRY_WITHIN_MS = 15_000L

private const val AUDIO_RETRY_COOLDOWN_MS = 60_000L

private const val ADVANCING_MIN_MS = 1_000L

private val REACH_TROUBLES = setOf(
    TroubleKind.NOT_CONNECTED,
    TroubleKind.SWITCH_ON,
    TroubleKind.SWITCHED_OFF,
    TroubleKind.WONT_WAKE,
)

private fun QueueEntry.itemId(): String = item.item.id.value

private fun QueueSnapshot.itemIds(): Set<String> = entries.mapTo(HashSet()) { it.itemId() }

private fun TargetQueueRequest.sentPlaces(wanted: List<PlayableItem>, goesOnWith: QueueEntry?): SentPlaces {
    val keeping = if (loop) emptySet() else wanted.filter { it.keepsItsPlace }.mapTo(HashSet()) { it.item.id.value }
    val picksTheStart = mode == QueueMode.PLAY || mode == QueueMode.REPLACE
    return SentPlaces(
        wanted.map { it.item.id.value },
        (places ?: emptyMap<String, Long>().takeIf { picksTheStart })?.filterKeys { it in keeping },
        from?.label,
        goesOnWith?.itemId(),
    )
}

private class HeldProbe(val presence: LinkPresence, val startedAtMs: Long)

private class PendingStart(val itemId: String, val index: Int, val ask: StartAsk, val acceptedAtMs: Long)

private class StartPoint(val ms: Long, val from: String)

private class Resolving(val itemId: String, val generation: Long, val beganAtMs: Long, val ask: StartAsk)

private class EarlyLookUp(
    val itemId: String,
    val picture: Boolean,
    val beganAtMs: Long,
    val result: Deferred<Result<Pair<TargetStream?, String?>>>,
)

private val INDEXED_ACTIONS = setOf(TargetAction.JUMP, TargetAction.REMOVE)

private const val UNREACHABLE_BRAKE_AFTER = 3

private val PLAY_AGAIN_ACTIONS =
    setOf(TargetAction.PLAY, TargetAction.NEXT, TargetAction.PREVIOUS, TargetAction.JUMP, TargetAction.STOP)

private fun TargetQueueRequest.playables(random: Random, targetId: String): List<PlayableItem> = items
    .mapNotNull { backup ->
        backup.toPlayable().also {
            if (it == null) Diag.warn("targets", "$targetId: ${backup.itemId} not playable, left out")
        }
    }
    .let { if (shuffle) it.shuffled(random) else it }

internal class StaleEdit(val state: TargetState) : RuntimeException("the queue changed under that edit")

internal sealed interface EnqueueResult {
    data class Accepted(val state: TargetState) : EnqueueResult
    data class Refused(val why: String) : EnqueueResult
}
