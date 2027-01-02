package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.home.JellyfinSeriesRun
import com.dewijones92.totum.data.queue.NextStack
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.QueueSnapshot.Companion.NOTHING_PLAYING
import com.dewijones92.totum.data.queue.QueueStore
import com.dewijones92.totum.data.queue.adoptingRoutesFrom
import com.dewijones92.totum.data.queue.appendingAll
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.queue.inserted
import com.dewijones92.totum.data.queue.insertingAllNext
import com.dewijones92.totum.data.queue.movingBefore
import com.dewijones92.totum.data.queue.movingTo
import com.dewijones92.totum.data.queue.placingNext
import com.dewijones92.totum.data.queue.puttingBack
import com.dewijones92.totum.data.queue.regrouping
import com.dewijones92.totum.data.queue.relocatingNext
import com.dewijones92.totum.data.queue.removing
import com.dewijones92.totum.data.queue.removingAt
import com.dewijones92.totum.data.queue.stampedSince
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.ItemShield
import com.dewijones92.totum.domain.LocalCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.NoShield
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayRoute
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlayedFrom
import com.dewijones92.totum.domain.Refusal
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.fillingSilenceFrom
import com.dewijones92.totum.domain.fromItsWholeFile
import com.dewijones92.totum.domain.isTooTallAtHome
import com.dewijones92.totum.domain.listening
import com.dewijones92.totum.domain.pictureForSwitching
import com.dewijones92.totum.domain.playedFrom
import com.dewijones92.totum.domain.routeNow
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.domain.toldTitle
import com.dewijones92.totum.domain.wentOnByItself
import com.dewijones92.totum.music.labelledForPlay
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.PlayRoutes
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackEvent
import com.dewijones92.totum.playback.PlaybackProblem
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.video.PictureLimit
import com.dewijones92.totum.video.VideoPlaybackLauncher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

/**
 * The app's single queue, unified across both pillars, and the spine of playback:
 * tapping anything anywhere lands here.
 *
 * The playing item is a **member** of the queue, addressed by a cursor, not something
 * living outside it. That is what makes jumping and advancing non-destructive —
 * moving the cursor leaves everything before it in place, so you can go back — and it
 * is what makes [peek] meaningful: playing something that never joins the queue.
 *
 * Entries are [PlayableItem]s, the same shape local playlists and play history store,
 * so "Play all" and "replay from history" need no conversion. Each carries an optional
 * [QueueGroup] tag naming the run it arrived in; the list itself stays flat, so
 * grouping costs playback nothing.
 *
 * Videos resolve just-in-time when they become current, so a queue of videos never
 * pre-extracts URLs that would expire. The whole thing is persisted through
 * [QueueStore] — cursor included — so it survives a restart.
 */
// The queue's whole command surface (add/insert/remove/reorder/jump/advance), each a
// small operation over one list plus a cursor. Splitting it would scatter the single
// owner of queue order, which is the point of the class.
@Suppress("TooManyFunctions", "LargeClass")
class PlaybackQueue(
    private val controller: PlaybackController,
    private val launcher: VideoPlaybackLauncher,
    private val scope: CoroutineScope,
    private val store: QueueStore = InMemoryQueueStore(),
    /**
     * Called when the user deliberately queues a single item, so the choice can be mirrored
     * somewhere else — today, to YouTube's Watch Later, which is how queueing something here
     * becomes a preference signal on the account.
     *
     * A hook rather than a YouTube dependency: the queue has no business knowing an account
     * exists, and the mirror is wired in AppContainer where every other integration lives.
     *
     * Deliberately NOT called by playAll or playNow. playAll is a bulk run — the shorts reel
     * hands over fifty items at a time and would bury Watch Later — and playNow means "I am
     * watching this now", which the watch-history sync already reports. Watch Later is for
     * intent, so only the two add-paths that express intent fire it.
     */
    private val onQueuedByUser: suspend (PlayableItem) -> Unit = {},
    /** Injected so the repeat guard is testable without waiting in real time. */
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * The downloaded copy of an item, if there is one — asked at play time, for every pillar.
     *
     * The queue cannot rely on handles for this: a handle is fixed when the item is queued, and the
     * auto-downloader finishes long afterwards. Consulting the store instead means "play the local
     * copy if we have one" is true for everything in the queue, which is what offline playback
     * actually requires.
     *
     * Carries the variant, not just the path: the automatic downloads are audio-only, and whether a
     * copy holds a picture decides whether it can stand in for streaming (see [routeNow]).
     */
    private val localCopy: suspend (MediaItemId) -> LocalCopy? = { null },
    private val atHome: (PlayableItem) -> HomeCopy? = { null },
    private val tallestHere: () -> Int? = { null },
    /**
     * Whether this device decodes a picture this tall at all, in software too: [tallestHere] is what it does well. It
     * only orders the ways that are left, because the height kept with an older copy can be its longer side.
     */
    private val decodesAtAll: (height: Int) -> Boolean = { true },
    private val lookUpKaraoke: suspend (PlayRoute.KaraokeStream) -> PlayRoute.AudioStream? = { null },
    /** A karaoke song whose singer was switched on or off without a new start; no other device can do that. */
    private val playsTheOtherFile: (MediaItemId) -> Boolean = { false },
    /**
     * Whether there is no usable network right now.
     *
     * Consulted so an item that can only come over the wire is declined immediately instead of
     * being attempted. Without it, playing a non-downloaded item on a plane spends the full stall
     * budget — a stall, two rescues, a give-up, about a minute — to reach a conclusion the device
     * already knew at the start, and every second of that is a spinner.
     */
    private val offline: () -> Boolean = { false },
    private val readyThePicture: suspend (PlayableItem) -> Unit = {},
    /**
     * Asks an item's source to get it ready again — the second thing to try when a stream dies.
     *
     * Pillar-routed by the caller (see `AppContainer`), and the SAME routing the prefetcher uses,
     * so "get this ready" means one thing in the app rather than two that could drift apart.
     */
    private val refresh: suspend (PlayableItem) -> Unit = {},
    private val newerSkips: suspend (PlayableItem) -> List<SkipSegment>? = { null },
    /**
     * Whether playback should be audio-only right now — the resolved Listen mode.
     *
     * Consulted for a torrent, which is one file carrying both tracks: the home server offers a
     * remuxed audio-only version at 2.1 MB/min against the video's 15.2, and this is what
     * decides to ask for it. Default false so tests and previews behave as before.
     */
    audioPreferred: () -> Boolean = { false },
    val pictureRule: PictureRule = PictureRule({ if (audioPreferred()) PlaybackMode.AUDIO else PlaybackMode.VIDEO }),
    private val sourceArtwork: () -> Map<SourceId, HttpUrl> = { emptyMap() },
    internal val passOver: (PlayableItem) -> String? = { null },
    internal val passOverChanges: Flow<Any?> = flowOf(Unit),
    /** Whether YouTube told us to wait. What it did not look up yet is then not asked for, one item after another. */
    internal val youTubeAsksToWait: () -> Boolean = { false },
    private val liveRadioGroup: () -> String? = { null },
    private val repeatOneOffForRun: (String) -> Boolean = { false },
    private val shield: ItemShield = NoShield,
    private val openExternally: (PlayableItem, HttpUrl) -> Boolean = { _, _ -> false },
    private val markPlayed: suspend (MediaItemId) -> Unit = {},
    private val limitOf: (MediaItem) -> PictureLimit? = { null },
    private val pictureIsElsewhere: () -> Boolean = { false },
    seriesRun: suspend (MediaItem) -> JellyfinSeriesRun? = { null },
    operations: Operations? = null,
    loadWaitMs: Long = QueueLoadGuard.DEFAULT_WAIT_MS,
    loadingQueueLabel: String = QueueLoadGuard.DEFAULT_LOADING_LABEL,
) {
    private val seriesRuns = SeriesRuns(seriesRun, offline)

    private val _state = MutableStateFlow(QueueSnapshot())

    private val _notices = MutableSharedFlow<QueueNotice>(extraBufferCapacity = NOTICE_BUFFER)
    val notices: SharedFlow<QueueNotice> = _notices.asSharedFlow()

    fun announce(notice: QueueNotice) {
        _notices.tryEmit(notice)
    }

    /** The queue and where playback is within it. */
    val state: StateFlow<QueueSnapshot> = _state.asStateFlow()

    private val _nowPlaying = MutableStateFlow<PlayableItem?>(null)

    /**
     * The item most recently handed to the player, whether or not it is a queue member.
     *
     * Distinct from `state.value.current` on purpose. The cursor answers "where are we in the
     * queue", which is -1 for a peek and for anything played before hydration lands — and the
     * player was using the cursor to decide whether to offer its item actions, so add-to-queue
     * and friends silently disappeared for exactly those items. "What is playing" and "where
     * is the cursor" are different questions and now have different answers.
     */
    val nowPlaying: StateFlow<PlayableItem?> = _nowPlaying.asStateFlow()

    private val _playedFrom = MutableStateFlow<Pair<MediaItemId, PlayedFrom>?>(null)

    val playedFrom: StateFlow<Pair<MediaItemId, PlayedFrom>?> = _playedFrom.asStateFlow()

    /**
     * The item the RUNGS act on — what is playing, falling back to the cursor.
     *
     * Every recovery rung used to read `_state.value.current`, which is the CURSOR, and the cursor is
     * -1 for a peek by design (see [nowPlaying], and `peek`'s own "cursor cleared by design"). So all
     * four rungs answered "nothing is playing" for any peeked item and the entire ladder was dead for a
     * first-class action — long-press → Peek, on Videos, Search and Podcasts rows. The pillar guard
     * added on 2026-08-18 asked the cursor too, closing the last rung that still happened to work.
     *
     * This is the third time this queue has confused the two questions; the other two are recorded on
     * [nowPlaying] and on `advanceFrom`. Hence one named accessor rather than four call sites.
     */
    private val playingNow: PlayableItem?
        get() = _nowPlaying.value ?: _state.value.current?.item

    private val rescueIntent = RescueIntent(controller, clock)

    private val streamingIntent = StreamingIntent(controller.state.map(::playingWantedId).distinctUntilChanged())

    val streamingNow: Flow<MediaItemId?> = streamingIntent.now

    private fun playingWantedId(state: PlaybackState?): MediaItemId? =
        state?.takeIf { it.wantsToPlay && !it.hasEnded }?.itemId

    private val mirroring = QueueMirror(scope, onQueuedByUser)

    private val _freshStarts = MutableSharedFlow<MediaItemId>(extraBufferCapacity = FRESH_START_BUFFER)

    private val _soundOrPicture = MutableStateFlow<Pair<MediaItemId, SoundOrPicture>?>(null)

    /** Why the item that was started last plays with or without its picture. */
    val soundOrPicture: StateFlow<Pair<MediaItemId, SoundOrPicture>?> = _soundOrPicture.asStateFlow()
    private val soundOnlyGivenUpOn = mutableSetOf<MediaItemId>()

    /** The item that plays from a copy at home taller than [tallestHere], because its stream would not play. */
    private var fromTallerCopy: MediaItemId? = null

    /** The item whose copy at home recovery gave up on: nothing goes back to it until the item is started again. */
    private var homeGivenUpOn: MediaItemId? = null

    /** The item whose stream was asked for since it was started, so that is no longer a way left. */
    private var streamAskedFor: MediaItemId? = null

    /** The item that plays, when nobody chose it: the queue went on to it by itself. */
    private var followedByItself: MediaItemId? = null

    private var lastFailureHere: Triple<MediaItemId, PlaybackProblem, Long>? = null

    private val _nothingLeftOf = MutableSharedFlow<MediaItemId>(extraBufferCapacity = FRESH_START_BUFFER)

    private data class InterruptedByPeek(val itemId: MediaItemId, val positionMs: Long)

    @Volatile
    private var interruptedByPeek: InterruptedByPeek? = null

    val hasInterruptedPeek: Boolean get() = interruptedByPeek != null

    /** An item that will not play in any way here, once it was told. The auto-advance goes on from there. */
    val nothingLeftOf: SharedFlow<MediaItemId> = _nothingLeftOf.asSharedFlow()
    val pictureOffers = PictureOffers(clock, pictureRule) { controller.playsOn.value != null }

    /** Forgets the refusal for [id] — the person has asked for the picture back. */
    fun wantsThePictureAgain(id: MediaItemId) {
        pictureRule.wantsThePictureAgain(id)
        launcher.startsAfresh()
        followedByItself = null
    }

    /**
     * Every play that was somebody's *intent* — a tap, an auto-advance, a peek — as opposed to
     * recovery replaying what is already current after a stream died.
     *
     * The distinction exists for one consumer, `StreamRecovery`, and one bug. Its retry budget is
     * per stuck point, and with no way to hear about a new start it kept counting: in report
     * 0.1.383 a video was correctly skipped after three failed recoveries, and the two hand-taps
     * that followed were then refused instantly — same item, same position, budget already spent
     * — so the app jumped to the next video without trying once. Emitted from [play], the single
     * place playback starts, so nothing can begin without saying so.
     */
    val freshStarts: SharedFlow<MediaItemId> = _freshStarts.asSharedFlow()

    private val loadGuard = QueueLoadGuard(
        scope = scope,
        loadWaitMs = loadWaitMs,
        clock = clock,
        operations = operations,
        loadingLabel = loadingQueueLabel,
        announce = ::announce,
    )

    private val saver = QueueSaver(store, loadGuard, ::announce)

    val hydrated: StateFlow<Boolean> get() = loadGuard.hydrated

    internal suspend fun awaitLoad(why: String) = loadGuard.awaitLoad(why)

    init {
        scope.launch { saver.saveAsAsked() }
        loadGuard.startLoad(
            load = { store.load().deduplicated() },
            applyLoaded = { saved -> _state.value = saved },
        )
        controller.events.onEach(::follow).launchIn(scope)
    }

    /**
     * One at a time and in the player's order. It can say in one go that it crossed to the next item and that this
     * device cannot play it, so the crossover is adopted first: what is judged is the item that the queue is on.
     */
    private suspend fun follow(event: PlaybackEvent) {
        when (event) {
            is PlaybackEvent.CrossedOver -> {
                val adopted = adoptCrossover(event.itemId)
                Diag.log(
                    "advance",
                    "${event.fromItemId.value} ${if (event.finished) "ended" else "was skipped"}; the player " +
                        "crossed to ${event.itemId.value} by itself -> queue adopted=$adopted",
                )
            }
            is PlaybackEvent.CarriedOn -> {
                Diag.log(
                    "queue",
                    "${event.itemId.value} carried on from ${event.fromMs}ms to ${event.toMs}ms, saying so",
                )
                _notices.tryEmit(QueueNotice.CarriedOn(event.toMs, origins.of(event.itemId, event.toMs)))
            }
            is PlaybackEvent.CouldNotPlay ->
                goOnWithWhatIsLeft(event.itemId, event.atMs, event.problem, event.hasSound)
            is PlaybackEvent.PictureLeftOut -> if (controller.playsOn.value == null && !playsAsSound(event.itemId)) {
                goOnWithWhatIsLeft(event.itemId, event.atMs, event.problem, event.hasSound)
            }
            is PlaybackEvent.Ended, is PlaybackEvent.RefusedThere -> Unit
        }
    }

    /**
     * A decoder here failed on [id], whatever it plays from. No recovery hears of that, because its stream is fine, and
     * the queue would stop there. So it goes on with what is left, best first: another picture of the same stream, the
     * stream itself when a copy at home was what played, its sound from the same place, the next item (ADR 327).
     */
    private fun goOnWithWhatIsLeft(id: MediaItemId, atMs: Long, problem: PlaybackProblem, hasSound: Boolean) {
        val item = playingNow?.takeIf { it.item.id == id }
        val stillPlays = problem is PlaybackProblem.NoDecoderForSound
        if (item == null || stillPlays || controller.playsOn.value != null) {
            tellOfTheProblem(id, problem, soundPlays = false)
            return
        }
        if (isTheSameFailureAgain(id, problem)) return
        val pictureMayBeAtFault = problem.isPicture ||
            (problem is PlaybackProblem.Failed && item.pictureForSwitching == Picture.YES)
        val losesItsPicture = pictureMayBeAtFault && !playsAsSound(id)
        scope.launch {
            val goesOn = losesItsPicture && rescueIntent.keeping(id, "rescue of a picture that fails here") {
                (problem.isPicture && launcher.playAnotherPicture(id, atMs, "$problem") != null) ||
                    playItsStreamInstead(item, atMs) ||
                    playItsSound(item, atMs, problem, hasSound)
            }
            if (!goesOn) nothingIsLeftOf(id, problem)
        }
    }

    private fun playsAsSound(id: MediaItemId): Boolean =
        _soundOrPicture.value?.takeIf { (of, _) -> of == id }?.second?.isSound == true

    /** The player can report one failure twice, 2 ms apart. Nothing can be started and fail again that fast. */
    private fun isTheSameFailureAgain(id: MediaItemId, problem: PlaybackProblem): Boolean {
        val now = clock()
        val again = lastFailureHere?.let { (of, last, at) ->
            of == id && last == problem && now - at < SAME_FAILURE_MS
        } == true
        lastFailureHere = Triple(id, problem, now)
        if (again) Diag.log("playback", "dewidebug ${id.value}: the same failure was reported twice; one is left out")
        return again
    }

    /** The copy at home does not show here. Its stream may, in a size or a codec that this device decodes. */
    private suspend fun playItsStreamInstead(item: PlayableItem, atMs: Long): Boolean {
        val id = item.item.id
        if (_playedFrom.value != id to PlayedFrom.PI || !streamIsLeft(id)) return false
        giveUpOnTheCopyAtHome(id)
        val plays = play(item, atMs, retry = true)
        if (!plays) homeGivenUpOn = null
        return plays
    }

    /** The sound alone, by the route that Listen takes, until the item is started again or Watch is tapped. */
    private suspend fun playItsSound(
        item: PlayableItem,
        atMs: Long,
        problem: PlaybackProblem,
        hasSound: Boolean,
    ): Boolean {
        val id = item.item.id
        val soundOfItsOwn = (item.handle as? PlayHandle.Podcast)?.audioUrl != null &&
            _playedFrom.value == id to PlayedFrom.STREAM
        if (!hasSound && !soundOfItsOwn) return false
        pictureRule.cannotShowHere(id)
        val plays = play(item, atMs, retry = true)
        Diag.warn(
            "playback",
            "dewidebug ${id.value}: this device cannot show its picture, so its sound plays from ${atMs}ms " +
                "[started=$plays hasSound=$hasSound soundOfItsOwn=$soundOfItsOwn problem=$problem]",
        )
        if (plays && playingNow?.item?.id == id) tellOfTheProblem(id, problem, soundPlays = true)
        return plays
    }

    private fun nothingIsLeftOf(id: MediaItemId, problem: PlaybackProblem) {
        tellOfTheProblem(id, problem, soundPlays = false)
        goOnPast(id, "$problem")
    }

    /**
     * What recovery says when it is done with [id]: its stream does not play or does not resolve any more, and there is
     * nothing instead on the disk, at home, or in its sound. It ends like every item that will not play here (ADR 327).
     */
    fun nothingIsLeftOfTheStream(id: MediaItemId) {
        val item = playingNow?.item?.takeIf { it.id == id }
        if (item == null) {
            Diag.log("playback", "dewidebug nothing is left of ${id.value}, but something else is current: no matter")
            return
        }
        goOnPast(id, refusals.announceNothingLeft(item, followedByItself = followedByItself == id))
    }

    private fun goOnPast(id: MediaItemId, why: String) {
        val state = controller.state.value?.takeIf { it.itemId == id }
        val paused = state?.wantsToPlay == false
        Diag.warn(
            "playback",
            "dewidebug ${id.value} will not play here in any way at all, so " +
                (if (paused) "the queue waits: it was paused" else "the queue may go on") + " [$why]",
        )
        if (playingNow?.item?.id == id) doNotRunOnInSilence(id, state)
        if (!paused) _nothingLeftOf.tryEmit(id)
    }

    /**
     * A track with no decoder is no error to the player: it runs on to an end that nobody heard, which would count as
     * played and start whatever follows an end. ▶️ tries the item again, and is answered, because somebody asked.
     */
    private fun doNotRunOnInSilence(id: MediaItemId, state: PlaybackState?) {
        if (followedByItself == id) followedByItself = null
        val running = state?.takeIf { it.wantsToPlay && (it.isPlaying || it.isBuffering) } ?: return
        if (controller.playsOn.value != null) return
        val at = running.positionMs
        Diag.log("playback", "dewidebug ${id.value} is stopped at ${at}ms: nothing of it is left to play")
        controller.setPlaying(false)
    }

    private fun tellOfTheProblem(id: MediaItemId, problem: PlaybackProblem, soundPlays: Boolean) {
        val queued = entryFor(id)
        val title = queued?.let { shield.titleOf(it.item) } ?: controller.state.value?.title ?: id.value
        refusals.announceProblem(title, id, problem, queued, soundPlays, followedByItself = followedByItself == id)
    }

    @Volatile
    var destination: QueueDestination? = null

    @Volatile
    var origins: StartOrigins = StartOrigins.None

    private fun redirected(
        items: List<PlayableItem>,
        mode: QueueMode,
        group: QueueGroup?,
        startAt: MediaItemId? = null,
        byYou: Boolean = true,
        local: Boolean = false,
    ): Boolean = byYou && !local && destination?.take(items, mode, group, startAt) == true

    /** Adds to the end of the queue, unless it is already queued: then it says so ([QueueNotice.AlreadyQueued]). */
    fun enqueue(item: PlayableItem, group: QueueGroup? = null, local: Boolean = false): Boolean =
        withoutExternal(listOf(item), "add-to-end").isNotEmpty() && (
            redirected(listOf(item), QueueMode.END, group, local = local) ||
                addingUnlessQueued("add-to-end", item) { snapshot, kept ->
                    snapshot.copy(entries = snapshot.entries + QueueEntry(kept, group))
                }
            )

    fun playNext(item: PlayableItem, group: QueueGroup? = null, local: Boolean = false): Boolean =
        withoutExternal(listOf(item), "play-next").isNotEmpty() && (
            redirected(listOf(item), QueueMode.NEXT, group, local = local) || playingNext(item, group)
            )

    private fun playingNext(item: PlayableItem, group: QueueGroup?): Boolean {
        if (loadGuard.deferIfLoading("play-next ${item.item.id.value}") { playingNextNow(item, group) }) return true
        return playingNextNow(item, group)
    }

    private fun playingNextNow(item: PlayableItem, group: QueueGroup?): Boolean {
        var notice: QueueNotice? = null
        var added = false
        mutate("play-next") { snapshot ->
            val at = snapshot.entries.indexOfFirst { it.item.item.id == item.item.id }
            when {
                at < 0 -> {
                    added = true
                    snapshot.placingNext(setOf(item.item.id), listOf(QueueEntry(item, group)))
                }
                at == snapshot.currentIndex -> {
                    notice = QueueNotice.AlreadyQueued(item = item, position = at + 1, playing = true, next = false)
                    snapshot.adoptingRoutesFrom(listOf(item))
                }
                else -> {
                    val placed = snapshot.relocatingNext(item, snapshot.entries[at].group)
                    val to = placed.entries.indexOfFirst { it.item.item.id == item.item.id }
                    notice = QueueNotice.MovedNext(item = item, from = at + 1, to = to + 1)
                    placed
                }
            }
        }
        val heard = notice
        if (heard != null) {
            Diag.log(
                "queue",
                "dewidebug play-next of ${item.item.id.value}: " + when (heard) {
                    is QueueNotice.MovedNext ->
                        "already queued, moved from #${heard.from} to #${heard.to} " +
                            "into the play-next chain (Dewi's morning flow: Play next on a queued item moves it)"
                    else -> "it is the playing item, nothing moved"
                },
            )
            _notices.tryEmit(heard)
        }
        if (added) mirroring.mirror(item)
        return heard == null || heard is QueueNotice.MovedNext
    }

    private fun withoutExternal(items: List<PlayableItem>, why: String): List<PlayableItem> {
        val (external, queueable) = items.partition { it.handle is PlayHandle.External }
        if (external.isNotEmpty()) {
            Diag.log(
                "queue",
                "dewidebug $why: ${external.size} of ${items.size} item(s) open in another app and are never " +
                    "queued (${external.take(LOGGED_EXTERNAL).joinToString { it.item.id.value }})",
            )
        }
        return queueable
    }

    private fun openTheAskedForExternal(items: List<PlayableItem>, startAt: MediaItemId?) {
        items.firstOrNull { startAt == null || it.item.id == startAt }?.let { openInTheirOwnApp(it, "play all") }
    }

    private fun openInTheirOwnApp(item: PlayableItem, why: String): Boolean {
        val external = item.handle as? PlayHandle.External ?: return false
        val opened = openExternally(item, external.url)
        Diag.log(
            "playback",
            "dewidebug external $why: \"${item.item.toldTitle.take(TITLE_CHARS)}\" ${external.url} -> " +
                if (opened) {
                    "handed to the other app, marked played"
                } else {
                    "nothing could open it, not marked played"
                },
        )
        if (opened) scope.launch { markPlayed(item.item.id) }
        return opened
    }

    fun playHere(items: List<PlayableItem>, mode: QueueMode, group: QueueGroup?, startAt: MediaItemId?) {
        Diag.log("queue", "playing ${items.size} item(s) on this phone ($mode): the target did not take them")
        placeAll(PlayPlacement.of(mode), items, group, startAt = startAt, local = true)
    }

    fun placeAll(
        placement: PlayPlacement,
        items: List<PlayableItem>,
        group: QueueGroup? = null,
        startAt: MediaItemId? = null,
        reason: PlayReason = PlayReason.Chosen(ChosenWay.TAP),
        local: Boolean = false,
    ) {
        val somethingPlaying = somethingIsPlaying()
        val startsRun = placement.startsRun(somethingPlaying)
        Diag.log(
            "queue",
            "dewidebug place-all ${placement.diagName} x${items.size}: ${nothingPlayingReason(somethingPlaying)} -> " +
                if (startsRun) "the run starts" else "the run only queues",
        )
        val placedHere = when (placement) {
            PlayPlacement.NOW -> {
                playAll(items, group, startAt = startAt, reason = reason, local = local)
                false
            }
            PlayPlacement.AFTER_CURRENT -> playNextRun(items, group, local)
            PlayPlacement.END -> enqueueRun(items, group, local)
        }
        if (placedHere && startsRun) startPlacedRun(items, startAt, reason, placement)
        val first = items.firstOrNull()?.item?.id ?: return Diag.log("queue", "dewidebug place-all: no items to place")
        val queued = _state.value.entries
        val at = queued.indexOfFirst { it.item.item.id == first }
        val label = group?.let { " as \"${it.title}\"" }.orEmpty()
        val landed = if (at >= 0) {
            "first item now at #${at + 1} of ${queued.size} on this phone (playing #${_state.value.currentIndex + 1})"
        } else {
            "first item is not in this phone's queue (sent to a device, or waiting for the queue to load)"
        }
        Diag.log("queue", "dewidebug place-all ${placement.diagName} x${items.size}$label: $landed")
    }

    private fun hasCurrentItem(): Boolean =
        controller.state.value != null && (_state.value.entries.isNotEmpty() || loadGuard.isLoading)

    private fun somethingIsPlaying(): Boolean =
        PlayPlacement.somethingLoaded(hasCurrentItem(), controller.state.value?.hasEnded == true)

    private fun nothingPlayingReason(somethingPlaying: Boolean): String {
        val state = controller.state.value
        val reason = if (state == null) {
            "no player state"
        } else {
            PlayPlacement.loadedReason(hasCurrentItem(), state.hasEnded)
        }
        val verdict = if (somethingPlaying) "something is loaded on this phone" else "nothing is loaded on this phone"
        return "$verdict ($reason)"
    }

    private fun startPlacedRun(
        items: List<PlayableItem>,
        startAt: MediaItemId?,
        reason: PlayReason,
        placement: PlayPlacement,
    ) {
        val run = items.filterNot { it.handle is PlayHandle.External }.distinctBy { it.item.id }
        val start = run.firstOrNull { it.item.id == startAt } ?: run.firstOrNull() ?: return
        val begin = {
            val index = _state.value.entries.indexOfFirst { it.item.item.id == start.item.id }
            Diag.log(
                "queue",
                "dewidebug place-all ${placement.diagName}: starting \"${start.item.toldTitle.take(TITLE_CHARS)}\" " +
                    "at #${index + 1} of ${_state.value.entries.size} because nothing was playing",
            )
            scope.launch {
                val played = playAt(index, reason = reason)
                if (played) pictureOffers.started(start, "place all")
            }
            Unit
        }
        if (!loadGuard.deferIfLoading("place-all start ${start.item.id.value}", begin)) begin()
    }

    fun moveUp(item: PlayableItem): Boolean {
        if (loadGuard.deferIfLoading("move-up ${item.item.id.value}") { moveUpNow(item) }) return true
        return moveUpNow(item)
    }

    private fun moveUpNow(item: PlayableItem): Boolean {
        var moved = false
        mutate("move-up") { snapshot ->
            val old = snapshot.entries.firstOrNull { it.item.item.id == item.item.id }
            if (old == null) {
                Diag.log("queue", "dewidebug move-up: ${item.item.id.value} has left the queue, nothing moved")
                snapshot
            } else {
                moved = snapshot.current?.item?.item?.id != item.item.id
                snapshot.relocatingNext(item, old.group)
            }
        }
        return moved
    }

    private fun addingUnlessQueued(
        why: String,
        item: PlayableItem,
        place: (QueueSnapshot, PlayableItem) -> QueueSnapshot,
    ): Boolean {
        if (loadGuard.deferIfLoading("$why ${item.item.id.value}") { addingUnlessQueuedNow(why, item, place) }) {
            return true
        }
        return addingUnlessQueuedNow(why, item, place)
    }

    private fun addingUnlessQueuedNow(
        why: String,
        item: PlayableItem,
        place: (QueueSnapshot, PlayableItem) -> QueueSnapshot,
    ): Boolean {
        var notice: QueueNotice.AlreadyQueued? = null
        mutate(why) { snapshot ->
            val at = snapshot.entries.indexOfFirst { it.item.item.id == item.item.id }
            if (at < 0) {
                notice = null
                place(snapshot, item)
            } else {
                notice = QueueNotice.AlreadyQueued(
                    item = item,
                    position = at + 1,
                    playing = at == snapshot.currentIndex,
                    next = at == snapshot.currentIndex + 1,
                )
                if (at == snapshot.currentIndex) snapshot.adoptingRoutesFrom(listOf(item)) else snapshot
            }
        }
        val already = notice
        if (already == null) {
            mirroring.mirror(item)
            return true
        }
        Diag.log(
            "queue",
            "dewidebug $why of ${item.item.id.value} not done: already queued at #${already.position} " +
                "(playing=${already.playing} next=${already.next}); asking whether to move it up",
        )
        _notices.tryEmit(already)
        return false
    }

    private fun noteAlreadyQueued(incoming: List<PlayableItem>, why: String) {
        val queued = _state.value.entries.mapTo(HashSet()) { it.item.item.id }
        val count = incoming.map { it.item.id }.distinct().count { it in queued }
        if (count == 0) return
        Diag.log(
            "queue",
            "dewidebug $why: $count of ${incoming.size} already queued, kept as the queue's own rule has it"
        )
        _notices.tryEmit(QueueNotice.SomeAlreadyQueued(count))
    }

    fun enqueueAll(
        items: List<PlayableItem>,
        group: QueueGroup? = null,
        local: Boolean = false,
        byYou: Boolean = true,
    ) {
        enqueueRun(items, group, local, byYou)
    }

    private fun enqueueRun(
        items: List<PlayableItem>,
        group: QueueGroup?,
        local: Boolean,
        byYou: Boolean = true,
    ): Boolean {
        if (items.isEmpty()) {
            Diag.log("queue", "add-to-end of nothing: queue left untouched")
            return false
        }
        val queueable = withoutExternal(items, "add-to-end x${items.size}")
        if (queueable.isEmpty()) return false
        if (queueable.size != items.size) return enqueueRun(queueable, group, local, byYou)
        if (redirected(items, QueueMode.END, group, local = local)) return false
        val label = group?.let { " as \"${it.title}\"" }.orEmpty()
        val action = "add-to-end x${items.size}$label"
        if (loadGuard.deferIfLoading(action) { enqueueAllNow(items, group, action, byYou) }) return true
        enqueueAllNow(items, group, action, byYou)
        return true
    }

    private fun enqueueAllNow(items: List<PlayableItem>, group: QueueGroup?, action: String, byYou: Boolean) {
        if (byYou) noteAlreadyQueued(items, action)
        mutate(action) { it.appendingAll(items, group) }
        mirroring.mirrorAll(items)
    }

    fun addToGroup(
        group: QueueGroup,
        items: List<PlayableItem>,
        spot: GroupSpot = GroupSpot.END,
        byYou: Boolean = true,
    ): Int {
        val queueable = withoutExternal(items, "add to \"${group.title}\" ($spot)").distinctBy { it.item.id }
        if (loadGuard.deferIfLoading("add to \"${group.title}\" ($spot)") {
                addToGroupNow(group, items, queueable, spot, byYou)
            }
        ) {
            return queueable.size
        }
        return addToGroupNow(group, items, queueable, spot, byYou)
    }

    private fun addToGroupNow(
        group: QueueGroup,
        items: List<PlayableItem>,
        queueable: List<PlayableItem>,
        spot: GroupSpot,
        byYou: Boolean,
    ): Int {
        val queued = _state.value.entries.mapTo(mutableSetOf()) { it.item.item.id }
        val fresh = queueable.filterNot { it.item.id in queued }
        if (byYou) noteAlreadyQueued(items, "add to \"${group.title}\" ($spot)")
        if (fresh.isEmpty()) {
            Diag.log("queue", "add to \"${group.title}\" ($spot): all ${items.size} already queued, nothing added")
            return 0
        }
        mutate("add x${fresh.size} to \"${group.title}\" ($spot)") { it.addedTo(group, fresh, spot) }
        return fresh.size
    }

    fun playNextAll(
        items: List<PlayableItem>,
        group: QueueGroup? = null,
        local: Boolean = false,
        byYou: Boolean = true,
    ) {
        playNextRun(items, group, local, byYou)
    }

    private fun playNextRun(
        items: List<PlayableItem>,
        group: QueueGroup?,
        local: Boolean,
        byYou: Boolean = true,
    ): Boolean {
        if (items.isEmpty()) {
            Diag.log("queue", "play-next of nothing: queue left untouched")
            return false
        }
        val queueable = withoutExternal(items, "play-next x${items.size}")
        if (queueable.isEmpty()) return false
        if (queueable.size != items.size) return playNextRun(queueable, group, local, byYou)
        if (redirected(items, QueueMode.NEXT, group, local = local)) return false
        val label = group?.let { " as \"${it.title}\"" }.orEmpty()
        val action = "play-next x${items.size}$label"
        if (loadGuard.deferIfLoading(action) { playNextAllNow(items, group, action, byYou) }) return true
        playNextAllNow(items, group, action, byYou)
        return true
    }

    private fun playNextAllNow(items: List<PlayableItem>, group: QueueGroup?, action: String, byYou: Boolean) {
        if (byYou) noteAlreadyQueued(items, action)
        mutate(action) { snapshot ->
            if (snapshot.anchor != null && items.any { it.item.id == snapshot.anchor }) {
                items.fold(snapshot) { acc, item -> acc.relocatingNext(item, group) }
            } else {
                snapshot.insertingAllNext(items, group)
            }
        }
        mirroring.mirrorAll(items)
    }

    /**
     * The app's normal "tap to play": puts [item] in the queue at the current
     * position and plays it, so pressing something never discards what was lined up.
     * An item already queued is moved rather than duplicated.
     */
    suspend fun playNow(
        item: PlayableItem,
        group: QueueGroup? = null,
        quiet: Boolean = false,
        byYou: Boolean = true,
        reason: PlayReason? = PlayReason.Chosen(ChosenWay.TAP),
        local: Boolean = false,
    ): Boolean {
        if (item.handle is PlayHandle.External) {
            return byYou && openInTheirOwnApp(item, "play now")
        }
        repeatTaps.repeatMs(item.item.id)?.let { sinceLast ->
            val title = item.item.toldTitle.take(TITLE_CHARS)
            Diag.warn("queue", "play-now REPEAT ${sinceLast}ms apart — ignored: $title")
            return true
        }
        return withWaitingAttempt(item.item, quiet) { waiting ->
            loadGuard.awaitLoad("play-now ${item.item.id.value}")
            if (playAsSeries(item, group, byYou, reason, local)) return@withWaitingAttempt true
            if (redirected(listOf(item), QueueMode.PLAY, group, item.item.id, byYou, local)) {
                return@withWaitingAttempt true
            }
            var index = NOTHING_PLAYING
            val kept = group ?: _state.value.entries.firstOrNull { it.item.item.id == item.item.id }?.group
            mutate("play-now${kept?.let { " (stays in \"${it.title}\")" }.orEmpty()}") { snapshot ->
                val withoutIt = snapshot.removing { it.item.item.id == item.item.id }
                withoutIt.inserted(listOf(QueueEntry(item, kept)), "play-now ${item.item.id.value}")
                    .also { index = it.place + 1 }
            }
            playAt(index, quiet = quiet, reason = reason, existingAttempt = waiting)
                .also { played -> if (played && byYou) pictureOffers.started(item, "play now") }
        }
    }

    private suspend fun withWaitingAttempt(
        item: MediaItem,
        quiet: Boolean = false,
        block: suspend (Starting?) -> Boolean,
    ): Boolean {
        val waiting = if (!quiet && loadGuard.isLoading) refusals.begin(item) else null
        var played = false
        return try {
            block(waiting).also { played = it }
        } finally {
            waiting?.let { refusals.end(it, played) }
        }
    }

    suspend fun playAsSeries(
        item: PlayableItem,
        group: QueueGroup? = null,
        byYou: Boolean = true,
        reason: PlayReason? = PlayReason.Chosen(ChosenWay.TAP),
        local: Boolean = false,
    ): Boolean {
        val queuedIn = _state.value.entries.firstOrNull { it.item.item.id == item.item.id }?.group
        val run = seriesRuns.forTap(item.item, group, queuedIn, byYou, reason) ?: return false
        playAll(
            run.items,
            run.group,
            startAt = item.item.id,
            reason = reason ?: PlayReason.Chosen(ChosenWay.TAP),
            local = local,
        )
        return true
    }

    private val refusals = PlayAttempts(shield, clock)
    val refusedTaps: SharedFlow<RefusedTap> get() = refusals.taps
    val starting: StateFlow<Starting?> get() = refusals.starting

    private val repeatTaps = RepeatTaps(clock)

    /**
     * Plays [items] as a run inserted after the current entry, starting with the
     * first. Deliberately does not replace the queue — an unwanted run is one
     * "remove these" away, whereas a replaced queue is gone. No-op if empty.
     */
    @Suppress("CyclomaticComplexMethod")
    fun playAll(
        items: List<PlayableItem>,
        group: QueueGroup? = null,
        byYou: Boolean = true,
        startAt: MediaItemId? = null,
        endsRepeatOne: Boolean = byYou,
        reason: PlayReason = PlayReason.Chosen(ChosenWay.TAP),
        local: Boolean = false,
    ) {
        val queueable = withoutExternal(items, "play-all(${items.size})")
        if (queueable.isEmpty()) {
            if (byYou) openTheAskedForExternal(items, startAt)
            return
        }
        val run = queueable.distinctBy { it.item.id }
        if (redirected(run, QueueMode.PLAY, group, startAt, byYou, local)) return
        val start = run.firstOrNull { it.item.id == startAt } ?: run.first()
        if (loadGuard.isLoading) {
            val waiting = refusals.begin(start.item)
            if (loadGuard.deferIfLoading("play-all(${run.size})") {
                    applyPlayAll(run, group, byYou, start, endsRepeatOne, reason, waiting)
                }
            ) {
                return
            }
            refusals.end(waiting, played = false)
        }
        applyPlayAll(run, group, byYou, start, endsRepeatOne, reason, existingAttempt = null)
    }

    @Suppress("LongParameterList")
    private fun applyPlayAll(
        run: List<PlayableItem>,
        group: QueueGroup?,
        byYou: Boolean,
        start: PlayableItem,
        endsRepeatOne: Boolean,
        reason: PlayReason,
        existingAttempt: Starting?,
    ) {
        if (group != null && endsRepeatOne && repeatOneOffForRun(group.title)) {
            _notices.tryEmit(QueueNotice.RepeatOneOff(group.title))
        }
        val ids = run.map { it.item.id }.toSet()
        if (byYou) {
            noteAlreadyQueued(
                run.filterNot { it.item.id == _state.value.current?.item?.item?.id },
                "play-all(${run.size})"
            )
        }
        var index = NOTHING_PLAYING
        val placeBefore = _state.value
        mutate("play-all(${run.size})") { snapshot ->
            val refreshed = snapshot.adoptingRoutesFrom(run)
            val playing = refreshed.current?.item?.item?.id
            refreshed
                .removing { entry -> entry.item.item.id in ids && entry.item.item.id != playing }
                .inserted(run.filterNot { it.item.id == playing }.map { QueueEntry(it, group) })
                .let { now -> if (group != null && playing in ids) now.regrouping(playing, group) else now }
                .also { now -> index = now.entries.indexOfFirst { it.item.item.id == start.item.id } }
        }
        Diag.log(
            "queue",
            "dewidebug play-all(${run.size}): \"${group?.title ?: "no group"}\" lands at #$index of " +
                "${_state.value.entries.size} [place before: current=${placeBefore.currentIndex} " +
                "anchor=${placeBefore.anchor?.value ?: "none"} place=${placeBefore.place} " +
                "(${placeBefore.placeHow}); place after: ${_state.value.place}]",
        )
        scope.launch {
            val played = playChosenByIdentity(start, index, reason, existingAttempt)
            if (played && byYou) pictureOffers.started(start, "play all")
        }
    }

    private suspend fun playChosenByIdentity(
        start: PlayableItem,
        chosenAt: Int,
        reason: PlayReason,
        existingAttempt: Starting?,
    ): Boolean {
        val now = _state.value.entries.indexOfFirst { it.item.item.id == start.item.id }
        if (now < 0) {
            Diag.log("queue", "dewidebug play-all: ${start.item.id.value} left the queue before it could start")
            return false
        }
        if (now != chosenAt) {
            Diag.log(
                "queue",
                "dewidebug play-all: ${start.item.id.value} was at #$chosenAt when chosen and is at #$now as it " +
                    "starts (the queue changed in between); starting it by identity",
            )
        }
        return playAt(now, reason = reason, existingAttempt = existingAttempt)
    }

    suspend fun peek(item: PlayableItem, reason: PlayReason = PlayReason.Chosen(ChosenWay.PEEK)): Boolean {
        if (item.handle is PlayHandle.External) return openInTheirOwnApp(item, "peek")
        return withWaitingAttempt(item.item) {
            loadGuard.awaitLoad("peek ${item.item.id.value}")
            val cursorBefore = _state.value.currentIndex
            val anchorBefore = _state.value.anchor
            val playingBefore = _nowPlaying.value
            val interruptedBefore = interruptedByPeek
            interruptedByPeek = rememberInterruptedForPeek(item.item.id, reason, cursorBefore)
            mutate("peek (the queue keeps its place)") {
                it.copy(currentIndex = NOTHING_PLAYING, anchor = it.current?.item?.item?.id ?: it.anchor)
            }
            val started = play(item, reason = reason)
            if (!started) {
                refusals.announce(item.item)
                Diag.log(
                    "queue",
                    "dewidebug refused peek of ${item.item.id.value}: it would not play, so " +
                        "\"${playingBefore?.item?.toldTitle?.take(TITLE_CHARS) ?: "nothing"}\" stays the playing " +
                        "item (cursor back to $cursorBefore, remembered place ${anchorBefore?.value ?: "none"})",
                )
                interruptedByPeek = interruptedBefore
                putBack("refused-peek-rolled-back", cursorBefore, anchorBefore, playingBefore)
            }
            started
        }
    }

    private fun rememberInterruptedForPeek(
        peekedId: MediaItemId,
        reason: PlayReason,
        cursorBefore: Int,
    ): InterruptedByPeek? {
        if (reason != PlayReason.Chosen(ChosenWay.PEEK)) return null
        val currentId = _state.value.current?.item?.item?.id
        val ended = currentId != null && controller.state.value?.let { it.itemId == currentId && it.hasEnded } == true
        return when {
            currentId != null && currentId != peekedId && !ended -> {
                val atMs = controller.state.value?.takeIf { it.itemId == currentId }?.positionMs ?: 0L
                Diag.log(
                    "queue",
                    "dewidebug peek of ${peekedId.value} interrupted ${currentId.value} at ${atMs}ms; " +
                        "it will resume when the peek finishes",
                )
                InterruptedByPeek(currentId, atMs)
            }
            cursorBefore == NOTHING_PLAYING && interruptedByPeek?.itemId != peekedId -> interruptedByPeek
            else -> null
        }
    }

    private fun putBack(why: String, cursor: Int, anchor: MediaItemId?, playing: PlayableItem?) {
        mutate(why) { it.copy(currentIndex = cursor, anchor = anchor) }
        _nowPlaying.value = playing
    }

    fun restorePlace(id: MediaItemId) {
        if (loadGuard.deferIfLoading("restore-place ${id.value}") { restorePlaceNow(id) }) return
        restorePlaceNow(id)
    }

    private fun restorePlaceNow(id: MediaItemId) {
        val before = _state.value
        if (before.currentIndex >= 0 || before.anchor != null) {
            Diag.log(
                "queue",
                "dewidebug the remembered place ${id.value} is not restored: the place is already held " +
                    "by ${before.placeHow}",
            )
            return
        }
        if (before.entries.none { it.item.item.id == id }) {
            Diag.log(
                "queue",
                "dewidebug the remembered place ${id.value} is no longer in the queue of ${before.entries.size}; " +
                    "plays will go to the head until something plays",
            )
        }
        mutate("the queue's place restored after a restart: after ${id.value}") { s -> s.copy(anchor = id) }
    }

    fun restoreNextStack(stack: NextStack) {
        if (loadGuard.deferIfLoading("restore-next-stack ${stack.tail.value}") { restoreNextStackNow(stack) }) return
        restoreNextStackNow(stack)
    }

    private fun restoreNextStackNow(stack: NextStack) {
        _state.value.takeIf { it.nextStack == null }?.let {
            mutate("the play-next chain restored after a restart: tail ${stack.tail.value}") { s ->
                s.copy(nextStack = stack)
            }
        }
    }

    fun jumpTo(
        index: Int,
        byYou: Boolean = true,
        reason: PlayReason = PlayReason.Chosen(ChosenWay.QUEUE_ROW),
        expected: MediaItemId? = null,
    ) {
        scope.launch {
            loadGuard.awaitLoad("jump-to-$index")
            val at = if (expected == null) index else stillAt(index, expected) ?: return@launch
            val tapped = _state.value.entries.getOrNull(at)?.item?.takeIf { byYou }
            if (playAt(at, reason = reason)) pictureOffers.startedAt(tapped)
        }
    }

    private fun stillAt(index: Int, id: MediaItemId): Int? {
        val entries = _state.value.entries
        if (entries.getOrNull(index)?.item?.item?.id == id) return index
        val moved = entries.indexOfFirst { it.item.item.id == id }.takeIf { it >= 0 }
        Diag.log(
            "queue",
            "dewidebug jump to row #$index (${id.value}): " + if (moved != null) {
                "it moved to #$moved before the jump, so #$moved plays"
            } else {
                "it left the queue of ${entries.size} before the jump, so nothing plays"
            },
        )
        return moved
    }

    fun playInstead(id: MediaItemId) {
        val entry = _state.value.entries.firstOrNull { it.item.item.id == id }
        if (entry == null) {
            Diag.log("queue", "play-instead: ${id.value} has already left the queue — nothing played")
            return
        }
        scope.launch { playInsteadOfCurrent(entry) }
    }

    suspend fun playInsteadOfCurrent(entry: QueueEntry): Boolean = withWaitingAttempt(entry.item.item) { waiting ->
        loadGuard.awaitLoad("play-instead ${entry.item.item.id.value}")
        val id = entry.item.item.id
        val title = entry.item.item.toldTitle.take(TITLE_CHARS)
        val snapshot = _state.value
        val chosenAt = snapshot.entries.indexOfFirst { it.item.item.id == id }
        if (chosenAt < 0) {
            Diag.log("queue", "play-instead: \"$title\" has already left the queue — nothing played")
            return@withWaitingAttempt false
        }
        val playingBefore = _nowPlaying.value
        val playing = if (playingBefore != null) {
            snapshot.entries.firstOrNull { it.item.item.id == playingBefore.item.id }
        } else {
            snapshot.current
        }
        if (playing?.item?.item?.id == id) {
            Diag.log("queue", "play-instead: \"$title\" is already playing — queue left alone")
            return@withWaitingAttempt true
        }
        if (playing == null) {
            Diag.log(
                "queue",
                "play-instead: nothing in the queue is playing or marked as playing, " +
                    "so \"$title\" plays where it is",
            )
            return@withWaitingAttempt playAt(
                chosenAt,
                reason = PlayReason.Chosen(ChosenWay.QUEUE_ROW),
                existingAttempt = waiting,
            )
        }
        playBefore(entry.item, playing.item, chosenAt, playingBefore, existingAttempt = waiting)
    }

    private suspend fun playBefore(
        chosen: PlayableItem,
        playing: PlayableItem,
        chosenAt: Int,
        playingBefore: PlayableItem?,
        existingAttempt: Starting? = null,
    ): Boolean {
        val id = chosen.item.id
        val title = chosen.item.toldTitle.take(TITLE_CHARS)
        val playingId = playing.item.id
        val playingTitle = playing.item.toldTitle.take(TITLE_CHARS)
        val cursorBefore = _state.value.currentIndex
        mutate("play-instead") { now -> now.movingBefore(id, playingId) }
        val index = _state.value.entries.indexOfFirst { it.item.item.id == id }
        Diag.log(
            "queue",
            "play-instead: \"$title\" takes slot $index; \"$playingTitle\" " +
                "(${if (playingBefore != null) "playing" else "marked as playing, not loaded"}) " +
                "moves to ${index + 1} and is up next",
        )
        if (playAt(index, reason = PlayReason.Chosen(ChosenWay.QUEUE_ROW), existingAttempt = existingAttempt)) {
            return true
        }
        Diag.log(
            "queue",
            "play-instead: \"$title\" would not play — putting it back at $chosenAt and " +
                "\"$playingTitle\" back as playing",
        )
        mutate("play-instead-rolled-back") { now ->
            now.movingTo(id, chosenAt, cursorOn = playingId, fallback = cursorBefore)
        }
        _nowPlaying.value = playingBefore
        return false
    }

    fun removeAt(index: Int) {
        mutate("remove-at-$index") { snapshot ->
            if (index !in snapshot.entries.indices) {
                snapshot
            } else {
                snapshot.removingAt(index)
            }
        }
    }

    /**
     * Removes [entry] BY IDENTITY and says where it was, or null when it is not in the queue.
     *
     * The screen's removal, and idempotent on purpose: `removeAt(index)` run twice deletes whatever row
     * has since slid into that slot, which is how one swipe took several items on e713eb8 (Dewi,
     * 2026-09-07). The swipe itself is gone — removal is a menu action now (Dewi, 2026-09-15) — but the
     * hazard is the index, not the gesture: any index read at composition is stale once the list moves.
     * Asked for the same entry again, this does nothing and says so.
     */
    fun remove(entry: QueueEntry): Int? {
        if (loadGuard.deferIfLoading("remove ${entry.item.item.id.value}") { removeNow(entry) }) return null
        return removeNow(entry)
    }

    private fun removeNow(entry: QueueEntry): Int? {
        val index = _state.value.entries.indexOfFirst { it.item.item.id == entry.item.item.id }
        if (index < 0) {
            Diag.log("queue", "remove ${entry.item.item.id.value}: not in the queue (already removed) — nothing done")
            return null
        }
        removeAt(index)
        return index
    }

    /**
     * Puts a removed [entry] back where it was — the Undo on the snackbar. [index] is where it sat before
     * [removeAt]; clamped, so an entry removed from the end of a queue that has since shrunk still
     * lands. The cursor moves with anything re-inserted above it, so what is playing stays playing.
     *
     * An entry already back by some other route is left alone: a second copy would give the list two
     * rows under one key, which a LazyColumn treats as a crash rather than a cosmetic fault. The newer,
     * explicit add wins and a stale Undo does nothing.
     */
    fun restoreAt(index: Int, entry: QueueEntry) {
        mutate("restore-at-$index") { snapshot ->
            val id = entry.item.item.id
            val back = snapshot.puttingBack(entry, index)
            val stillPlayingIt = back !== snapshot && snapshot.currentIndex == NOTHING_PLAYING &&
                _nowPlaying.value?.item?.id == id
            if (!stillPlayingIt) return@mutate back
            val at = back.entries.indexOfFirst { it.item.item.id == id }
            Diag.log("queue", "restore ${id.value}: still what is playing, so it is current at $at again")
            back.copy(currentIndex = at, anchor = null)
        }
    }

    internal fun reorder(why: String, change: (QueueSnapshot) -> QueueSnapshot) = mutate(why, change)

    private val searches = AtomicInteger()

    val findsAnother: Boolean get() = searches.get() > 0

    internal suspend fun <T> whileFindingAnother(find: suspend () -> T): T {
        searches.incrementAndGet()
        return try {
            find()
        } finally {
            searches.decrementAndGet()
        }
    }

    fun clear() {
        interruptedByPeek = null
        mutate("clear") { QueueSnapshot() }
    }

    /**
     * Starts the entry after the one that is PLAYING, skipping any that fail to play (an expired
     * or private video, a broken item) so one bad entry cannot strand the rest.
     *
     * Advances from what is playing rather than from the stored cursor, and that distinction is
     * the whole bug this fixes. A peeked item plays with the cursor at -1 **by design**, so
     * `currentIndex + 1` was `0` — and when the peeked item was itself somewhere in the queue,
     * "advancing" replayed the very video that had just finished. A real report (0.1.199): peek at
     * 19:11, ended at 19:27, `advance=true`, and the next transition was the same id. It then
     * ended again and was refused as "already handled", leaving playback stuck until Dewi moved
     * it by hand.
     *
     * Suspending, so the returned value is the truth. It used to return `true` the moment an index
     * existed, before the coroutine had tried anything — which is why the trail said `advance=true`
     * while nothing had actually moved on, and why the report was harder to read than it should
     * have been.
     */
    suspend fun playNextInQueue(count: Int = 1): Boolean = step(FORWARD, landOn = count)

    suspend fun continueInKind(): Boolean {
        resumeInterruptedPeek()?.let { return it }
        return step(FORWARD, keepTo = _nowPlaying.value?.item?.listening)
    }

    private suspend fun resumeInterruptedPeek(): Boolean? {
        val saved = interruptedByPeek ?: return null
        interruptedByPeek = null
        val index = _state.value.entries.indexOfFirst { it.item.item.id == saved.itemId }
        if (index < 0) {
            Diag.log(
                "queue",
                "dewidebug peek finished, but interrupted ${saved.itemId.value} is no longer queued; advancing",
            )
            return null
        }
        Diag.log(
            "queue",
            "dewidebug peek finished: resuming interrupted ${saved.itemId.value} at index $index " +
                "from ${saved.positionMs}ms",
        )
        val resumed = playAt(
            index,
            rollBackOnRefusal = true,
            reason = _state.value.entries[index].arrivedNext(),
            startPositionMs = saved.positionMs,
        )
        return if (resumed) true else null
    }

    suspend fun playPreviousInQueue(): Boolean {
        val positionMs = controller.state.value?.positionMs ?: 0L
        if (positionMs > RESTART_BEFORE_PREVIOUS_MS) {
            Diag.log("queue", "previous: ${positionMs}ms in, so back to the start of this item")
            controller.seekTo(0)
            return true
        }
        return step(BACKWARD).also { moved -> if (!moved) controller.seekTo(0) }
    }

    /**
     * What playing on would start, without starting it — so the next item can be resolved
     * BEFORE it is needed.
     *
     * Shares [advanceFrom] with the advance itself rather than re-deriving "next", because two
     * definitions of the same thing is precisely the bug that made a finished video replay
     * itself: one place asked the cursor, the other asked what was playing.
     */
    fun peekNext(): PlayableItem? =
        _nowPlaying.value?.item.let { playing ->
            nextAfterThePlace(_state.value, playing?.id, playing?.listening, passOver)
        }

    suspend fun armNext(allowStream: Boolean): Boolean {
        val queued = (peekNext() ?: return false).withSourceArtwork(sourceArtwork())
            .labelledForPlay(_state.value, liveRadioGroup())
        val chosenBefore = choices
        val decision = decide(queued)
        val route = (decision.route as? PlayRoute.KaraokeStream)?.takeIf { allowStream }?.let { lookUpKaraoke(it) }
            ?: decision.route
        if (chosenBefore != choices) {
            Diag.log(
                "gapless",
                "dewidebug not arming ${queued.item.id.value}: a newer choice was made while its route was " +
                    "decided (choice #$choices, started at #$chosenBefore)",
            )
            return false
        }
        armedAtChoice = choices
        return QueueArming(controller, launcher, newerSkips).arm(
            queued,
            route,
            onDisk = decision.onDisk,
            sound = ArmedSound(pictureRefused = decision.sound.isOfTheItemItself, listening = decision.audio),
            allowStream = allowStream,
        )
    }

    suspend fun adoptCrossover(to: MediaItemId): Boolean {
        loadGuard.awaitLoad("adopt-crossover ${to.value}")
        if (armedAtChoice != choices) {
            Diag.log(
                "gapless",
                "not adopting ${to.value}: something newer was chosen after it was put in line " +
                    "(choice #$choices, armed at #${armedAtChoice ?: "none"}); that choice plays instead",
            )
            return false
        }
        val index = _state.value.entries.indexOfFirst { it.item.item.id == to }
        if (index < 0) {
            Diag.warn("gapless", "the player crossed to ${to.value}, which is no longer in the queue")
            return false
        }
        Diag.log("queue", "crossed over to index $index of ${_state.value.entries.size}; adopting it")
        return playAt(index, quiet = true, reason = _state.value.entries[index].arrivedNext())
    }

    /**
     * Moves the cursor to [index] and plays it; false when out of range or unplayable.
     *
     * ROLLS BACK on refusal. The cursor moved first and nothing put it back, and since [mutate] is what
     * triggers `store.save`, a failed advance PERSISTED the move. Over a mostly-unstreamed queue the
     * advance loop walks every remaining entry, so one auto-advance offline parked the cursor on the
     * last item: `upNext` then reads empty, every later advance says "nothing after cursor N", and a
     * 97-item queue looks finished even after the network returns — across a restart, because it was
     * saved. Offline is the ordinary trigger, since `routeNow` refuses everything with no copy on disk.
     *
     * The cursor is restored rather than left alone up front, because `play` -> `route` reads
     * `_state.value.current` to decide what to play, so the move has to happen before the attempt.
     */
    internal suspend fun playAt(
        index: Int,
        rollBackOnRefusal: Boolean = false,
        quiet: Boolean = rollBackOnRefusal,
        reason: PlayReason?,
        existingAttempt: Starting? = null,
        startPositionMs: Long = 0,
    ): Boolean {
        loadGuard.awaitLoad("play-at-$index")
        val entry = _state.value.entries.getOrNull(index)
        if (entry == null) {
            existingAttempt?.let { refusals.end(it, played = false) }
            return false
        }
        val cursorBefore = _state.value.currentIndex
        val anchorBefore = _state.value.anchor
        val playingBefore = _nowPlaying.value
        val interruptedBefore = interruptedByPeek
        interruptedByPeek = null
        mutate("play-at-$index") { it.copy(currentIndex = index, anchor = null) }
        val attempt = when {
            quiet -> null
            existingAttempt != null -> existingAttempt
            else -> refusals.begin(entry.item.item)
        }
        var played = false
        try {
            played = play(entry.item, startPositionMs = startPositionMs, reason = reason)
        } finally {
            attempt?.let { refusals.end(it, played) }
        }
        if (played) return true
        if (!quiet) refusals.announce(entry.item.item)
        if (rollBackOnRefusal && cursorBefore != index) {
            Diag.log(
                "queue",
                "index $index would not play — putting the cursor back to $cursorBefore " +
                    "(remembered place ${anchorBefore?.value ?: "none"}) and " +
                    "\"${playingBefore?.item?.toldTitle?.take(TITLE_CHARS) ?: "nothing"}\" back as playing",
            )
            interruptedByPeek = interruptedBefore
            putBack("play-at-$index-rolled-back", cursorBefore, anchorBefore, playingBefore)
        }
        return false
    }

    /**
     * Every change goes through here, so nothing can bypass the hydration guard.
     *
     * [why] names the operation, because the snapshot alone is ambiguous in exactly the way
     * that matters: a cursor of -1 is what both a "peek" and a hydration-with-nothing-playing
     * look like, and telling them apart decided whether an auto-advance failure was a bug or
     * by design. One word of intent per mutation makes the trail readable.
     */
    /**
     * A row learns what it is playing. A link shared by its id is queued as "YouTube video <id>" with
     * no date, author or duration; the moment it resolves, whatever the row lacked is filled in and
     * persisted, so the queue stops showing a placeholder (reported 2026-09-06: rows with no date).
     * Only silence is filled — see [fillingSilenceFrom] — and an unchanged row is not rewritten.
     */
    fun adoptFacts(resolved: MediaItem) {
        if (loadGuard.deferIfLoading("adopt-facts ${resolved.id.value}") { adoptFactsNow(resolved) }) return
        adoptFactsNow(resolved)
    }

    private fun adoptFactsNow(resolved: MediaItem) {
        val snapshot = _state.value
        val learned = snapshot.entries.map { entry ->
            if (entry.item.item.id != resolved.id) return@map entry
            val filled = entry.item.item.fillingSilenceFrom(resolved)
            if (filled === entry.item.item) entry else entry.copy(item = entry.item.copy(item = filled))
        }
        if (learned == snapshot.entries) {
            Diag.log("queue", "${resolved.id.value} resolved; its row already knew everything")
            return
        }
        mutate("row ${resolved.id.value} learned title/date/author from its resolution") { it.copy(entries = learned) }
    }

    private fun mutate(why: String, block: (QueueSnapshot) -> QueueSnapshot) {
        if (loadGuard.deferIfLoading(why) { applyMutation(why, block = block) }) return
        applyMutation(why, block = block)
    }

    internal suspend fun replaceOnceLoaded(
        why: String,
        block: (QueueSnapshot) -> QueueSnapshot,
    ): Pair<QueueSnapshot, QueueSnapshot>? {
        loadGuard.awaitLoad(why)
        if (!loadGuard.canPersist) return null
        val before = _state.value
        applyMutation(why, stampNewRows = false, block)
        return before to _state.value
    }

    internal suspend fun writeForTheNextStart(snapshot: QueueSnapshot) = store.replace(snapshot)

    private fun applyMutation(why: String, stampNewRows: Boolean = true, block: (QueueSnapshot) -> QueueSnapshot) {
        val earlier = _state.value.entries.mapTo(HashSet()) { it.item.item.id }
        _state.update { before ->
            val changed = block(before)
            if (stampNewRows) changed.stampedSince(before, Instant.ofEpochMilli(clock())) else changed
        }
        val now = _state.value
        val undated = now.entries.map { it.item.item }.filter { it.id !in earlier && it.saysNoDate }
        if (undated.isNotEmpty()) {
            Diag.log(
                "facts",
                "$why: ${undated.size} item(s) entered the queue with no date: " +
                    undated.take(UNDATED_SHOWN).joinToString { "${it.id.value} (source=${it.sourceId.value})" },
            )
        }
        val viewless = now.entries.map { it.item }.filter { it.item.id !in earlier && it.saysNoViews }
        if (viewless.isNotEmpty()) {
            Diag.log(
                "facts",
                "$why: ${viewless.size} item(s) entered the queue with no views, by source: " +
                    viewless.groupingBy { it.item.sourceId.value }.eachCount().entries
                        .joinToString { "${it.key}=${it.value}" } +
                    "; first: " + viewless.take(UNDATED_SHOWN).joinToString { it.item.id.value },
            )
        }
        Diag.log(
            "queue",
            "$why: size=${now.entries.size} current=${now.currentIndex} " +
                "playing=${now.current?.item?.item?.toldTitle ?: "-"}",
        )
        if (loadGuard.canPersist) {
            saver.ask(now)
        } else {
            Diag.warn(
                "queue",
                "dewidebug refused to save queue after $why: size=${now.entries.size} current=${now.currentIndex} " +
                    "[reason=${loadGuard.saveBlockReason}]",
            )
        }
    }

    private val modeSwitch = QueueModeSwitch(controller, {
        playingNow
    }, { playNow(it, byYou = false) }) { item, position, video ->
        becameCurrent(item, fresh = true, reason = null, isSwitch = true)
        if (position <= 0) origins.starting(item.item.id)
        route(item, position, forceVideo = video)
    }

    suspend fun playInChosenMode(item: PlayableItem): Boolean = modeSwitch.play(item)

    suspend fun switchCurrentMode(expected: MediaItemId, forceVideo: Boolean = false): Boolean {
        val before = _soundOrPicture.value
        val changed = modeSwitch.current(expected, forceVideo)
        // What plays goes on as it was, so the reason for it stays, and with it the way to ask again.
        val after = _soundOrPicture.value
        if (!changed && before?.first == expected && after?.first == expected) {
            _soundOrPicture.compareAndSet(after, before)
        }
        return changed
    }

    suspend fun followTheDevice(device: String?): Boolean {
        val item = playingNow ?: return false
        val id = item.item.id
        val now = _soundOrPicture.value?.takeIf { it.first == id }?.second
        if (now == null || controller.placeOf(id) == null || item.pictureForSwitching != Picture.YES) return false
        val wanted = decide(item).sound
        val otherFile = playsTheOtherFile(id)
        if (wanted.isSound == now.isSound && !otherFile) {
            _soundOrPicture.compareAndSet(id to now, id to wanted)
            return false
        }
        // Not before: the choice looks on the disk and at home, and the player moves on meanwhile.
        val atMs = controller.placeOf(id) ?: return false
        val where = device ?: "this phone"
        Diag.log(
            "playback",
            "dewidebug ${id.value} goes from $now to $wanted on $where at ${atMs}ms, otherFile=$otherFile",
        )
        controller.disarmNext("${id.value} gets another file for another device")
        val changed = rescueIntent.keeping(id, "switch", "the device changed") {
            controller.jumps.switchedAt(id, atMs)
            play(item, atMs, retry = true)
        }
        if (!changed) {
            val pictureIsMissing = now.isSound && !wanted.isSound
            val stays = if (pictureIsMissing) SoundOrPicture.Sound(SoundWhy.PICTURE_NOT_LOADED) else now
            _soundOrPicture.compareAndSet(id to wanted, id to stays)
            if (pictureIsMissing) _notices.tryEmit(QueueNotice.StaysWithoutItsPicture(item, device))
        }
        return changed
    }

    /**
     * Replays whatever is current from [positionMs] — how an expired stream is recovered.
     *
     * Goes back through [play] rather than nudging the player, because for a video that
     * routing is what re-resolves the URL: the queue holds the stable watch URL, never the
     * signed one that died.
     *
     * [playsOn] is for a player that shows itself paused because it failed, and not because anybody paused it.
     */
    suspend fun replayCurrent(
        positionMs: Long,
        reason: PlayReason? = null,
        expected: MediaItemId? = null,
        askedBy: String = "replay",
        playsOn: Boolean = false,
    ): Boolean {
        val item = playingNow ?: return false
        if (expected != null && item.item.id != expected) {
            rescueIntent.dropped(askedBy, expected, item.item.id)
            return true
        }
        // It has been played to its end, so what was jumped to before that is over.
        if (reason == PlayReason.RepeatOne) controller.jumps.startedAfresh(item.item.id)
        return rescueIntent.keeping(item.item.id, "replay", askedBy, playsOn) { replayNow(item, positionMs, reason) }
    }

    private suspend fun replayNow(item: PlayableItem, positionMs: Long, reason: PlayReason?): Boolean {
        if (decide(item).route.isFromDisk()) {
            forgetResolved(item.item.id)
            Diag.log(
                "playback",
                "replaying ${item.item.id.value} from the copy on disk at ${positionMs}ms — no fresh stream " +
                    "needed, so no extraction first",
            )
            return play(item, positionMs, retry = true, reason = reason)
        }
        // Recovery is the only caller, and it exists to get a FRESH stream — so the cached
        // resolution has to go first. Without this the replay hits the resolver cache and asks
        // the same dead URL again: a real report (0.1.277) shows three "recoveries" eight
        // seconds apart, each logging "cache hit … skipped extraction", after which a perfectly
        // playable video was skipped as broken.
        forgetResolved(item.item.id)
        // And for everything that is NOT a video, ask its source to get ready again — which for a
        // torrent means telling the home server to restart the remux behind its audio stream.
        //
        // Without this the rescue was far weaker than it looked for the other pillars: forgetting
        // a cached resolution only means anything for a video, so replaying a torrent or a podcast
        // re-requested the identical address. A fresh connection sometimes helps; a source that has
        // been asked to produce the stream again helps more, and it is the only second thing there
        // is to try. Found by writing the stall tests on 2026-08-03, not by a report.
        runCatching { refresh(item) }.onFailure {
            if (it is CancellationException) throw it
            Diag.warn("playback", "could not refresh ${item.item.id.value} before replaying", it)
        }
        return play(item, positionMs, retry = true, reason = reason)
    }

    /**
     * Drops any cached resolution for [itemId], so the next play of it must resolve afresh.
     *
     * Called by recovery the moment a stream fails, not just when it replays. A signed URL that
     * has 403'd is dead for everyone, and leaving it in the cache is what made the hand-taps in
     * report 0.1.383 hopeless: `cache hit for ytZiDr1NLQc (play), skipped extraction` handed back
     * the address that had failed four times seconds earlier.
     *
     * Only a video has a resolution to forget; anything else re-requests its source through
     * [refresh], which belongs to an actual replay rather than to every failure — restarting a
     * torrent's remux on the home server is not free.
     */
    fun forgetResolved(itemId: MediaItemId) {
        val handle = entryFor(itemId)?.handle as? PlayHandle.Video ?: return
        launcher.forgetResolved(handle.watchUrl)
    }

    /** The queued (or peeked) item with this id, if the queue still knows about it. */
    private fun entryFor(itemId: MediaItemId): PlayableItem? =
        _nowPlaying.value?.takeIf { it.item.id == itemId }
            ?: _state.value.entries.firstOrNull { it.item.item.id == itemId }?.item

    /**
     * Plays [queued]; returns whether it actually started.
     *
     * [retry] marks recovery replaying what is already current, which is the one start that is
     * NOT a new intent — everything else announces itself on [freshStarts] so recovery's retry
     * budget starts over. Getting that backwards would make recovery reset its own budget on
     * every attempt and retry a dead item forever.
     */
    private suspend fun play(
        queued: PlayableItem,
        startPositionMs: Long = 0,
        retry: Boolean = false,
        streamRefused: Boolean = false,
        forceAudio: Boolean = false,
        takeTaller: Boolean = false,
        reason: PlayReason? = null,
    ): Boolean {
        if (retry && !rescueIntent.stillWanted(queued.item.id, playingNow?.item?.id)) return true
        // Recorded before routing, so a peek and a queued play are equally "playing".
        becameCurrent(queued, fresh = !retry, reason = reason)
        if (!retry && startPositionMs <= 0) origins.starting(queued.item.id)
        if (!retry && !forceAudio) warnIfBeyondThisDevice(queued)
        return route(queued, startPositionMs, streamRefused, forceAudio, takeTaller = takeTaller)
    }

    private fun warnIfBeyondThisDevice(queued: PlayableItem) {
        if (pictureRule.of(queued.item).isSound) return
        val limit = limitOf(queued.item) ?: return
        if (pictureIsElsewhere()) {
            Diag.log("queue", "${queued.item.id.value} is beyond this phone ($limit), but a TV shows it; no warning")
            return
        }
        Diag.log("queue", "${queued.item.id.value} starts anyway, though this device cannot show its picture ($limit)")
        _notices.tryEmit(QueueNotice.BeyondThisDevice(limit))
    }

    internal var plays = 0L
        private set
    private val asksToPlay = MutableStateFlow(0L)
    internal val playsAskedFor: StateFlow<Long> = asksToPlay.asStateFlow()
    private var choices = 0L
    private var armedAtChoice: Long? = null

    /** [isSwitch]: between sound and picture. Nobody asked for the item afresh, so a jump in it still counts. */
    private fun becameCurrent(
        queued: PlayableItem,
        fresh: Boolean,
        reason: PlayReason?,
        isSwitch: Boolean = false,
    ) {
        plays++
        if (fresh) choices++
        if (fresh && reason?.wentOnByItself == false) asksToPlay.update { it + 1 }
        deferredHandOver.drop()?.let {
            Diag.log(
                "playback",
                "${it.id.value}: the deferred switch to its download is dropped: ${queued.item.id.value} was " +
                    "started, and a start takes the copy on its own",
            )
        }
        refusals.supersededBy(queued.item.id)
        _nowPlaying.value = queued
        if (reason != null) controller.setPlayReason(queued.item.id, reason)
        if (fresh) {
            fromTallerCopy = null
            homeGivenUpOn = null
            streamAskedFor = null
            followedByItself = queued.item.id.takeIf { reason?.wentOnByItself == true }
            pictureRule.startsAfresh()
            launcher.startsAfresh()
            if (!isSwitch) controller.jumps.startedAfresh(queued.item.id)
            rescueIntent.freshPlay(queued.item.id)
            _freshStarts.tryEmit(queued.item.id)
        }
    }

    /**
     * Plays whatever is current WITHOUT its stream — the last thing to try before giving up on an
     * item and moving on.
     *
     * Recovery calls this once its retries are spent. Everything else about routing is unchanged;
     * the single difference is that an audio-only copy of a video is now allowed to stand in,
     * because the alternative is no longer "watch it properly" but "do not play it at all".
     * See [routeNow]'s `streamRefused`.
     *
     * Returns false when there is nothing on the disk either, which is when moving on is right.
     */
    /**
     * Keeps the current item playing as SOUND when its picture cannot be served.
     *
     * The last rung before an item is abandoned. Measured 2026-08-18: a 97-minute video offered 19
     * video formats and not one carried a solved `n`, while 73 of its 77 audio formats did — so
     * watching it past the first megabyte is not a choice the app can make, and the alternative to
     * sound is silence.
     */
    suspend fun playCurrentWithoutThePicture(positionMs: Long): Boolean {
        val id = playingNow?.item?.id ?: return false
        return rescueIntent.keeping(id, "sound-only rescue") { playCurrentWithoutThePictureNow(positionMs) }
    }

    private suspend fun playCurrentWithoutThePictureNow(positionMs: Long): Boolean {
        val item = playingNow ?: return false
        // The PILLAR, like both neighbours in this ladder already check. Without it the rung asked the
        // launcher for a fallback while the launcher still held the last VIDEO it resolved -- a podcast
        // never goes through the launcher at all -- so a failing episode was "rescued" with a
        // completely different item's soundtrack, at the episode's position, and `attempts` reset so it
        // was never abandoned. Found by a podcast audit, 2026-08-18.
        // Whether the ITEM has a soundtrack to fall back to -- not which pillar it belongs to. A
        // TORRENT is a PlayHandle.Podcast and DOES have a picture, and carries a purpose-built
        // audio-only stream (15.2 MB/min against 2.1). Guarding on the pillar refused the one
        // podcast-pillar item this rung could actually rescue, and logged "a PODCAST item has no
        // picture to lose" while its audioUrl sat right there -- two situations, one false line.
        val handle = item.handle
        if (handle is PlayHandle.Podcast) {
            val audioOnly = handle.audioUrl
            if (audioOnly == null) {
                Diag.log(
                    "playback",
                    "no sound-only rescue for ${item.item.id.value}: it is already audio, so there is " +
                        "no picture to drop",
                )
                return false
            }
            Diag.log("playback", "keeping the sound for ${item.item.id.value} from its audio-only stream")
            // streamRefused stays FALSE on purpose. `routeNow` refuses outright when it is set --
            // rightly, since asking again for the stream that just died would loop -- but the
            // audio-only URL is a DIFFERENT address, which is the entire point of this rung. The
            // `rescues` cap is what bounds it if that one fails too.
            return play(item, positionMs, retry = true, forceAudio = true)
        }
        if (handle !is PlayHandle.Video) {
            Diag.log(
                "playback",
                "no sound-only rescue for ${item.item.id.value}: a ${handle.pillar} item played from " +
                    "${handle::class.simpleName} has no separate soundtrack to fall back to",
            )
            return false
        }
        val kept = launcher.listenIfPossible(item.item.id, positionMs) || playItsSoundAfterHome(item, positionMs)
        // STICKY, or the next automatic route undoes it -- see [PictureChoices].
        if (kept && playingNow?.item?.id == item.item.id) {
            pictureRule.gaveUpOn(item.item.id)
            _soundOrPicture.value = item.item.id to SoundOrPicture.Sound(SoundWhy.PICTURE_GIVEN_UP)
        }
        Diag.log(
            "playback",
            if (kept) {
                "keeping the sound without the picture from ${positionMs}ms — " +
                    "the video stream will not serve"
            } else {
                "no audio-only stream to fall back to; the picture was all there was"
            },
        )
        return kept
    }

    /**
     * The stream's own sound once the copy at home was given up on. That copy did not come through the launcher, which
     * then holds nothing to take the sound from, so the stream is looked up again, here and once: from then on the
     * launcher holds it.
     */
    private suspend fun playItsSoundAfterHome(item: PlayableItem, positionMs: Long): Boolean {
        val id = item.item.id
        if (homeGivenUpOn != id || launcher.holds(id) || offline()) return false
        Diag.log("playback", "dewidebug ${id.value}: the copy at home will not play; asking its stream for the sound")
        return play(item, positionMs, retry = true, forceAudio = true)
    }

    /**
     * Goes on with the current item from its whole file, when what plays is the sound-only stream made from it. For
     * the rest of the session, so that nothing goes back to a stream that has been given up on.
     */
    suspend fun playCurrentFromItsWholeFile(positionMs: Long): Boolean {
        val item = playingNow ?: return false
        val id = item.item.id
        val soundOnly = (decide(item).route as? PlayRoute.AudioStream)?.viaAudioOnlyUrl == true
        if (!soundOnly || item.item.mediaUrl == null) {
            Diag.log("playback", "dewidebug ${id.value} does not go on from its whole file [soundOnly=$soundOnly]")
            return false
        }
        Diag.warn(
            "playback",
            "dewidebug the sound-only stream of ${id.value} ended at ${positionMs}ms; going on from its whole file, " +
                "which uses more data",
        )
        soundOnlyGivenUpOn += id
        return rescueIntent.keeping(id, "whole-file rescue") { play(item, positionMs, retry = true) }
    }

    /**
     * Plays the current item over SABR, keeping the picture the ordinary streams refused.
     *
     * Video only: SABR is a YouTube protocol, so a podcast has nothing to rescue this way and says so
     * rather than failing quietly. Returns false whenever there is no SABR answer, which is the ladder's
     * cue to keep walking down to the sound.
     */
    suspend fun playCurrentOverSabr(positionMs: Long): Boolean {
        val id = playingNow?.item?.id ?: return false
        return rescueIntent.keeping(id, "SABR rescue") { playCurrentOverSabrNow(positionMs) }
    }

    private suspend fun playCurrentOverSabrNow(positionMs: Long): Boolean {
        val item = playingNow ?: return false
        // Offline FIRST, and cheaply. SABR is a network route, so with no network it cannot succeed —
        // and this rung sits in the give-up ladder, which offline IS the path to "step over this and
        // play the next one". A doomed /player request in the middle of that delays the skip: adding
        // the rung turned OfflineQueuePlaybackTest red with "still on never-downloaded after 20000ms".
        if (offline()) {
            Diag.log("playback", "no SABR rescue for ${item.item.id.value}: offline, so it cannot serve")
            return false
        }
        val handle = item.handle
        if (handle !is PlayHandle.Video) {
            Diag.log("playback", "no SABR rescue for a ${handle.pillar} item — SABR is a YouTube protocol")
            return false
        }
        val rescued = launcher.playAsRescue(item.item, handle.watchUrl, positionMs)
        Diag.log(
            "playback",
            if (rescued) {
                "rescued ${item.item.id.value} over SABR from ${positionMs}ms — " +
                    "the picture is capped at 1080p30 but present"
            } else {
                "SABR could not rescue ${item.item.id.value} either"
            },
        )
        return rescued
    }

    suspend fun playCurrentOneHeightLower(positionMs: Long): Boolean {
        val id = playingNow?.item?.id ?: return false
        return rescueIntent.keeping(id, "step-down rescue") { playCurrentOneHeightLowerNow(positionMs) }
    }

    private fun playCurrentOneHeightLowerNow(positionMs: Long): Boolean {
        val item = playingNow ?: return false
        val handle = item.handle
        if (handle !is PlayHandle.Video) {
            Diag.log(
                "playback",
                "no step-down rescue for ${item.item.id.value}: a ${handle.pillar} item has no picture ladder",
            )
            return false
        }
        val rung = launcher.stepOneHeightDown(item.item.id.value, positionMs, "weak link after a failed stream")
        Diag.log(
            "playback",
            if (rung != null) {
                "dewidebug stepped ${item.item.id.value} down to ${rung.text}, keeping the place at ${positionMs}ms"
            } else {
                "dewidebug no lower height to step ${item.item.id.value} to"
            },
        )
        return rung != null
    }

    suspend fun playCurrentWithoutItsStream(positionMs: Long): Boolean {
        val id = playingNow?.item?.id ?: return false
        return rescueIntent.keeping(id, "rescue from the disk") { playCurrentWithoutItsStreamNow(positionMs) }
    }

    private suspend fun playCurrentWithoutItsStreamNow(positionMs: Long): Boolean {
        val item = playingNow ?: return false
        giveUpOnTheCopyAtHome(item.item.id)
        return play(item, positionMs, retry = true, streamRefused = true)
    }

    /** Recovery asks for the disk first of all, when it is done with what plays. Here that is a copy at home. */
    private fun giveUpOnTheCopyAtHome(id: MediaItemId) {
        if (_playedFrom.value != id to PlayedFrom.PI) return
        homeGivenUpOn = id
        fromTallerCopy = null
        Diag.log("playback", "dewidebug ${id.value}: the copy at home is given up on until it is started again")
    }

    /** Whether what plays is a copy at home, so that there is a stream to go on with, or was one. */
    fun playsFromHome(): Boolean =
        playingNow?.item?.id?.let { _playedFrom.value == it to PlayedFrom.PI } == true

    private fun streamIsLeft(id: MediaItemId): Boolean = streamAskedFor != id && !offline()

    /**
     * Plays the current item from its stream, picture and all, when the copy at home was the first choice and was given
     * up on. False when that is not so, or the stream was asked for before: it answers once.
     */
    suspend fun playCurrentFromItsStream(positionMs: Long): Boolean {
        val item = playingNow ?: return false
        val id = item.item.id
        if (homeGivenUpOn != id || !streamIsLeft(id)) return false
        Diag.warn("playback", "dewidebug ${id.value}: the copy at home will not play; going on from its stream")
        return rescueIntent.keeping(id, "rescue by its stream") { play(item, positionMs, retry = true) }
    }

    /**
     * Plays the current item from a copy at home that was passed over as too tall, always with its picture: only
     * trying tells whether this device shows it. [decodesAtAll] says when it is tried: [beforeTheSound] of the stream,
     * or after it. False for the other of the two, and when there is no such copy or it was tried.
     */
    suspend fun playCurrentFromTallerCopy(positionMs: Long, beforeTheSound: Boolean): Boolean {
        val item = playingNow ?: return false
        val height = decide(item).tallerAtHome
        val likelyShown = height?.let(decodesAtAll)
        Diag.log(
            "playback",
            "dewidebug the taller copy at home of ${item.item.id.value} is asked for, beforeTheSound=$beforeTheSound " +
                "[height=${height ?: "none left to try"} decodesAtAll=${likelyShown ?: "-"}]",
        )
        if (likelyShown != beforeTheSound) return false
        return rescueIntent.keeping(item.item.id, "rescue from the taller copy at home") {
            play(item, positionMs, retry = true, streamRefused = true, takeTaller = true)
        }
    }

    /**
     * Picks a route with [routeNow] and carries it out — the only place playback starts.
     *
     * Both pillars go through the one decision. They used to have one branch each, and the
     * branches disagreed: the podcast side asked the download store for a local copy and the
     * video side never did, so a downloaded YouTube item was refused in airplane mode with its
     * file on the disk (Dewi, 2026-08-06). Whatever else changes, that asymmetry cannot come
     * back without deleting this call.
     */
    /**
     * The pillar is the ITEM's, never the presentation's.
     *
     * The two audio routes used to hand the player `MediaKind.PODCAST` — meaning "play this as
     * audio", not "this is a podcast" — and everything downstream believed it. `WatchHistorySync`
     * skips anything that is not a video, so **a YouTube video played from a downloaded file was
     * invisible to Dewi's own account**, which with auto-download-audio on is most of his
     * listening. Report 0.1.376 has it plainly: four plays, and only the streamed one reached
     * YouTube. The pillar badge and the mini-player icon were wrong for the same reason.
     *
     * Listen-mode STREAMING was never affected — that goes through the launcher, which lets the
     * `kind` parameter default to VIDEO. Only these two routes were wrong.
     *
     * Whether a picture is shown is `PlaybackState.hasVideo`'s business, and always was.
     */
    private val recentRoutes = RecentRoutes()

    @Volatile
    private var lastRoute: Pair<MediaItemId, PlayRoute>? = null

    private val deferredHandOver = DeferredHandOver()

    suspend fun handOverToTheDownload(itemId: MediaItemId): Boolean {
        val item = playingNow?.takeIf { it.item.id == itemId }
        val streaming = lastRoute?.let { (id, route) -> id == itemId && !route.isFromDisk() } == true
        val state = controller.state.value?.takeIf { it.itemId == itemId }
        if (item == null || !streaming || state == null) return false
        val positionMs = state.positionMs
        // Another file than the one whose picture failed here, and capped at what this device shows.
        if (localCopy(itemId)?.audioOnly == false) pictureRule.startsAfresh()
        val now = decide(item).route
        if (!now.isFromDisk()) {
            Diag.log(
                "playback",
                "${itemId.value} finished downloading while streaming, but the copy does not stand in: " +
                    "it would still be ${now.describe()}",
            )
            return false
        }
        if (DeferredHandOver.isHealthy(state)) {
            deferredHandOver.defer(itemId, positionMs)
            Diag.log(
                "playback",
                "${itemId.value} finished downloading while streaming healthily at ${positionMs}ms " +
                    "(buffered ${state.bufferedPositionMs - positionMs}ms ahead): the switch to ${now.describe()} " +
                    "waits for a pause, a stall or a seek, because swapping now stops the sound for about a second",
            )
            return false
        }
        return swapToTheDownload(item, now, positionMs, "it is not playing steadily")
    }

    suspend fun handOverAtABreak(state: PlaybackState?): Boolean =
        when (val verdict = deferredHandOver.judge(state)) {
            DeferredHandOver.Verdict.Wait -> false
            is DeferredHandOver.Verdict.Drop -> {
                Diag.log(
                    "playback",
                    "${verdict.pending.id.value}: the deferred switch to its download is dropped: ${verdict.reason}",
                )
                false
            }
            is DeferredHandOver.Verdict.SwapNow -> swapAtABreak(verdict)
        }

    private suspend fun swapAtABreak(verdict: DeferredHandOver.Verdict.SwapNow): Boolean {
        val id = verdict.pending.id
        val item = playingNow?.takeIf { it.item.id == id } ?: return false
        val now = decide(item).route
        if (!now.isFromDisk()) {
            Diag.log(
                "playback",
                "${id.value}: the deferred switch to its download no longer applies: it would be ${now.describe()}",
            )
            return false
        }
        val waited = verdict.positionMs - verdict.pending.deferredAtMs
        return swapToTheDownload(item, now, verdict.positionMs, "${verdict.trigger}, ${waited}ms after it finished")
    }

    fun watchForHandOverBreaks() {
        scope.launch { controller.state.collect { handOverAtABreak(it) } }
    }

    private suspend fun swapToTheDownload(item: PlayableItem, now: PlayRoute, positionMs: Long, why: String): Boolean {
        val id = item.item.id
        deferredHandOver.drop()
        Diag.log("playback", "${id.value} switching to ${now.describe()} at ${positionMs}ms: $why")
        return rescueIntent.keeping(id, "hand over to the download") { play(item, positionMs, retry = true) }
    }

    private fun refreshSkips(item: PlayableItem) {
        scope.launch { newerSkips(item)?.let { controller.updateSkipSegments(item.item.id, it) } }
    }

    private data class Decision(
        val route: PlayRoute,
        val onDisk: LocalCopy?,
        val offline: Boolean,
        val audio: Boolean,
        val sound: SoundOrPicture,
        /** How tall the copy at home is that was passed over, or is taken now, as taller than [tallestHere]. */
        val tallerAtHome: Int?,
    )

    private suspend fun decide(
        queued: PlayableItem,
        streamRefused: Boolean = false,
        forceAudio: Boolean = false,
        forceVideo: Boolean = false,
        takeTaller: Boolean = false,
    ): Decision {
        val onDisk = localCopy(queued.item.id)
        val offlineNow = offline()
        val overTheNetwork = queued.comesOverTheNetwork(onDisk)
        val asked = when {
            forceVideo -> SoundOrPicture.Picture(PictureWhy.ASKED_FOR)
            forceAudio -> SoundOrPicture.Sound(SoundWhy.PICTURE_GIVEN_UP)
            else -> pictureRule.of(queued.item, overTheNetwork)
        }
        val audioNow = asked.isSound
        val home = homeCopyOf(queued, onDisk, leftToItsOwnRung = streamRefused && !takeTaller)
        val tallest = tallestFor(queued, home)
        val offered = if (queued.item.id in soundOnlyGivenUpOn) queued.fromItsWholeFile() else queued
        val route = offered.routeNow(
            onDisk,
            offline = offlineNow,
            audioPreferred = audioNow,
            streamRefused = streamRefused,
            atHome = home,
            tallestHere = tallest,
        )
        val tallerAtHome = home?.takeIf { !audioNow && !offlineNow && offered.isTooTallAtHome(it, tallest) }?.height
        if (home != null) {
            Diag.log(
                "queue",
                "dewidebug ${queued.item.id.value}: a finished copy at home is offered (${home.url}) " +
                    "[height=${home.height ?: "not known"} tallestHere=${tallest ?: "any"} audio=$audioNow " +
                    "tooTall=${tallerAtHome != null} streamRefused=$streamRefused]",
            )
        }
        val sound = if (!asked.isSound && offlineNow && (route as? PlayRoute.File)?.audioOnly == true) {
            SoundOrPicture.Sound(SoundWhy.ONLY_THE_SOUND_IS_SAVED)
        } else {
            asked
        }
        Diag.log("playback", "dewidebug ${queued.item.id.value} as $sound [${pictureRule.inputs(overTheNetwork)}]")
        return Decision(route, onDisk, offlineNow, audioNow, sound, tallerAtHome)
    }

    /** Whether playing [queued] now would ask YouTube for it: no copy of it is at hand, and no lookup. */
    internal suspend fun asksYouTubeFor(queued: PlayableItem): Boolean {
        val route = decide(queued).route as? PlayRoute.VideoStream ?: return false
        return !launcher.isLookedUp(route.watchUrl)
    }

    private fun homeCopyOf(queued: PlayableItem, onDisk: LocalCopy?, leftToItsOwnRung: Boolean): HomeCopy? =
        if (onDisk != null || leftToItsOwnRung || queued.item.id == homeGivenUpOn) null else atHome(queued)

    private fun tallestFor(queued: PlayableItem, home: HomeCopy?): Int? =
        if (home == null || fromTallerCopy == queued.item.id) null else tallestHere()

    /** From here on this play treats the copy at home like any other: it is replayed, and then given up on. */
    private fun takeTallerCopy(id: MediaItemId, decision: Decision) {
        val height = decision.tallerAtHome?.takeIf { decision.route.playedFrom() == PlayedFrom.PI } ?: return
        fromTallerCopy = id
        Diag.warn(
            "playback",
            "dewidebug ${id.value}: its stream will not play, so the copy at home plays, though it is taller than " +
                "this device decodes well [height=$height tallestHere=${tallestHere() ?: "any"}]",
        )
    }

    private suspend fun route(
        listed: PlayableItem,
        startPositionMs: Long,
        streamRefused: Boolean = false,
        /** Forces the audio-only route, for the rescue rung that IS "play this without its picture". */
        forceAudio: Boolean = false,
        forceVideo: Boolean = false,
        takeTaller: Boolean = false,
    ): Boolean {
        val queued = listed.withSourceArtwork(sourceArtwork()).labelledForPlay(_state.value, liveRadioGroup())
        // Claimed for EVERY route, before anything is chosen. A route to a file reaches the
        // controller directly, so without claiming it here a streaming resolve still in flight
        // would land later and take playback back to the network — which is exactly what report
        // 0.1.390 did, ten seconds after the downloaded audio had started playing.
        val request = launcher.beginPlay()
        val startedAt = plays
        val decision = decide(queued, streamRefused, forceAudio, forceVideo, takeTaller)
        if (startedAt != plays) {
            Diag.log(
                "queue",
                "not playing ${queued.item.id.value}: something newer started while its route was decided"
            )
            return true
        }
        val route = decision.route
        takeTallerCopy(queued.item.id, decision)
        refusals.note((route as? PlayRoute.Refused)?.reason)
        val onDisk = decision.onDisk
        val offlineNow = decision.offline
        val audioNow = decision.audio
        // The decision AND its inputs, because a report can only ever answer the question it
        // was given the numbers for. "Skipped" with no copy and "skipped" with a copy it chose
        // not to use are the same line otherwise, and telling them apart is the whole diagnosis.
        val routeLine = "route ${queued.item.id.value} -> ${route.describe()} " +
            "[handle=${queued.handle.label} " +
            "copy=${onDisk?.let { if (it.audioOnly) "audio-only" else "full" } ?: "none"} " +
            "offline=$offlineNow listen=$audioNow streamRefused=$streamRefused kind=${queued.item.contentKind}]"
        Diag.log("playback", routeLine)
        recentRoutes.remember(routeLine)
        lastRoute = queued.item.id to route
        _soundOrPicture.value = queued.item.id to decision.sound
        _playedFrom.value = route.playedFrom()?.let { queued.item.id to it }
        if (route.playedFrom() == PlayedFrom.STREAM) streamAskedFor = queued.item.id
        Diag.log("playback", "dewidebug ${queued.item.id.value} playing from ${route.playedFrom() ?: "nowhere"}")
        val streams = route.playedFrom() == PlayedFrom.STREAM || route.playedFrom() == PlayedFrom.PI
        if (streams) {
            PlayRoutes.forget(queued.item.id.value)
            Diag.log(
                "download",
                "dewidebug ${queued.item.id.value} is about to stream; the auto-download is told now, " +
                    "not when the player has it"
            )
        }
        streamingIntent.decided(queued.item.id.takeIf { streams })
        val started = try {
            startRoute(decision, queued, startPositionMs, request, forceVideo)
        } finally {
            streamingIntent.handedOver(queued.item.id)
        }
        if (!streamRefused) refusals.cameTo(queued.item.id, started)
        // A video that is gone from its site never gets as far as the player, so no recovery would bring the copy back.
        if (started || route !is PlayRoute.VideoStream || decision.tallerAtHome == null) return started
        return route(listed, startPositionMs, streamRefused = true, forceVideo = forceVideo, takeTaller = true)
    }

    private suspend fun startRoute(
        decision: Decision,
        queued: PlayableItem,
        startPositionMs: Long,
        request: Long,
        forceVideo: Boolean,
    ): Boolean {
        val route = decision.route
        val onDisk = decision.onDisk
        val audioNow = decision.audio
        return when (route) {
            is PlayRoute.File -> {
                val audioOnly = route.audioOnly
                launcher.playLocal(
                    route.playable.item,
                    route.path,
                    onDisk?.skipSegments.orEmpty(),
                    startPositionMs = startPositionMs,
                    kind = queued.pillar,
                    audioOnly = audioOnly,
                    picture = queued.pictureForSwitching,
                    subtitles = onDisk?.captions.orEmpty(),
                )
                refreshSkips(queued)
                if (audioOnly && queued.pillar == MediaKind.VIDEO) scope.launch { readyThePicture(queued) }
                true
            }
            is PlayRoute.VideoStream ->
                launcher.play(
                    route.playable.item,
                    route.watchUrl,
                    startPositionMs,
                    request,
                    audioOnly = decision.sound.isOfTheItemItself || pictureRule.of(queued.item).isOfTheItemItself,
                    forceVideo = forceVideo,
                )
            is PlayRoute.AudioStream -> {
                launcher.playStream(route, queued, startPositionMs, listening = audioNow, request = request)
                if (route.fromHome) refreshSkips(queued)
                true
            }
            is PlayRoute.KaraokeStream -> {
                val found = lookUpKaraoke(route)
                if (launcher.supersededWhileLookedUp(queued.item.id, request)) return true
                if (found == null) {
                    refusals.note(Refusal.SongNotFound)
                } else {
                    launcher.playStream(found, queued, startPositionMs, listening = audioNow, request = request)
                }
                found != null
            }
            is PlayRoute.External -> openInTheirOwnApp(route.playable, "route")
            is PlayRoute.Refused -> false
        }
    }
}

/** Null when [id] is over, or is not what plays. */
private fun PlaybackController.placeOf(id: MediaItemId): Long? =
    state.value?.takeIf { it.itemId == id && !it.hasEnded }?.positionMs

/** How a route reads in the trail: what was chosen, and where the bytes come from. */
internal fun PlayRoute.describe(): String = when (this) {
    is PlayRoute.VideoFile -> "the downloaded video at $path"
    is PlayRoute.AudioFile -> "the downloaded audio at $path"
    is PlayRoute.VideoStream -> "streaming the video from $watchUrl"
    is PlayRoute.AudioStream -> if (viaAudioOnlyUrl) "streaming its audio-only version" else "streaming it"
    is PlayRoute.KaraokeStream -> if (soundOnly) "looking up its sound" else "looking up its film"
    is PlayRoute.External -> "opening it in its own app at $url"
    is PlayRoute.Refused -> when (reason) {
        Refusal.NothingToPlay -> "refused: there is nothing to play"
        Refusal.NotOnThisDevice -> "refused: not downloaded and there is no network"
        Refusal.SongNotFound -> "refused: the karaoke page did not give the song"
        Refusal.StreamWillNotPlay -> "refused: the stream will not play and there is no copy on disk"
    }
}

/**
 * Drops repeats, keeping the first of each and carrying the cursor with the entry it points at.
 *
 * Applied on load, so a queue already polluted by the duplicating add-paths repairs itself on
 * next launch rather than staying broken forever. It is also what makes the list safe to key by
 * item id alone: duplicate keys in a LazyColumn are a crash, and the old key had to include the
 * index to stay unique — which defeated Compose's item identity, so reordering lost per-item
 * state and never animated.
 */
internal fun QueueSnapshot.deduplicated(): QueueSnapshot {
    val unique = entries.distinctBy { it.item.item.id }
    if (unique.size == entries.size) return this
    Diag.warn("queue", "dropped ${entries.size - unique.size} duplicate entries on load")
    return copy(entries = unique, currentIndex = current?.let(unique::indexOf) ?: NOTHING_PLAYING)
}

/**
 * How close two identical play-now calls have to be to count as one. Well below a
 * deliberate double-tap, well above the ~170ms storm a real report showed, so it collapses
 * the storm without swallowing anything intended.
 */
private const val TITLE_CHARS = 60
private const val LOGGED_EXTERNAL = 3
private const val RESTART_BEFORE_PREVIOUS_MS = 5_000L
private const val SAME_FAILURE_MS = 50L

/** Room for a burst of starts, so a play is never dropped because nobody has collected yet. */
private const val FRESH_START_BUFFER = 8
private const val NOTICE_BUFFER = 8

private const val UNDATED_SHOWN = 5
