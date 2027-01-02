package com.dewijones92.totum.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaMetadata
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.LogOnChange
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.ItemShield
import com.dewijones92.totum.domain.Listening
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.NoShield
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PictureRung
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.SegmentSkip
import com.dewijones92.totum.domain.SegmentSkipDecider
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.SourceSkips
import com.dewijones92.totum.domain.describe
import com.dewijones92.totum.domain.inWords
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.showKey
import com.dewijones92.totum.domain.skipTargetFor
import com.dewijones92.totum.playback.cast.CastLadderLines
import com.dewijones92.totum.playback.cast.CastStatus
import com.dewijones92.totum.playback.cast.LocalManifests
import com.dewijones92.totum.playback.cast.NearbyCastSession
import com.dewijones92.totum.playback.cast.NearbyCommandWire
import com.dewijones92.totum.playback.cast.RisingCount
import com.dewijones92.totum.playback.cast.SendingsHeard
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.control.SoundSent
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.nearbyConnection
import com.dewijones92.totum.playback.cast.nearbyMiss
import com.dewijones92.totum.playback.cast.nearbyScreen
import com.dewijones92.totum.playback.cast.newRefusalThere
import com.dewijones92.totum.playback.cast.wentAway
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds
import androidx.media3.common.MediaItem as Media3MediaItem

/**
 * [PlaybackController] backed by a [MediaController] connected to
 * [PlaybackService]. Commands issued before the async connection completes
 * are queued and replayed on connect.
 */
// The one adapter binding the app's PlaybackController seam to Media3; its
// method count is the interface surface plus a few small private helpers, and
// collapsing them to satisfy the counter would only duplicate logic.
@Suppress("TooManyFunctions", "LargeClass")
public class Media3PlaybackController(
    context: Context,
    private val scope: CoroutineScope,
    private val progressStore: PlaybackProgressStore = NoOpPlaybackProgressStore,
    private val speedStore: PlaybackSpeedStore = NoOpPlaybackSpeedStore,
    private val boostStore: VolumeBoostStore = NoOpVolumeBoostStore,
    private val onPlay: (MediaItem, MediaKind) -> Unit = { _, _ -> },
    private val silenceMode: StateFlow<SilenceMode> = MutableStateFlow(SilenceMode.DEFAULT),
    private val rewindOnResume: StateFlow<Boolean> = MutableStateFlow(true),
    private val sourceSkips: StateFlow<Map<SourceId, SourceSkips>> = MutableStateFlow(emptyMap()),
    private val silentTailEnds: StateFlow<Boolean> = MutableStateFlow(true),
    captionStore: CaptionStore = InMemoryCaptionStore(),
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val shield: ItemShield = NoShield,
) : PlaybackController {

    private val _state = MutableStateFlow<PlaybackState?>(null)
    private val playingNow = PlayingSignal()
    private val remoteEnd = RemoteEnd(standIn = ::standInFor)

    // extraBufferCapacity so an emit from the player's main-thread callback never suspends.
    private val _streamFailures = MutableSharedFlow<StreamFailure>(extraBufferCapacity = 1)

    // Buffered, because an end is emitted from the player's main-thread callback and must never
    // suspend it — and REPLAY of zero, because an event is news: a consumer subscribing later
    // must not be told about an end that happened before it was listening, which is precisely
    // the "already ended on connect" case the old state-watching code had to special-case.
    private val _events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = EVENT_BUFFER)
    override val state: StateFlow<PlaybackState?> = _state
    private val _castDevice = MutableStateFlow<String?>(null)
    override val castDevice: StateFlow<String?> = _castDevice
    private val _playsOn = MutableStateFlow<PlaysOn?>(null)
    override val playsOn: StateFlow<PlaysOn?> = _playsOn

    private val _screens = MutableStateFlow(ScreenTargets())
    override val screens: StateFlow<ScreenTargets> = _screens
    private val _screenWantsAnItem = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val screenWantsAnItem: Flow<Unit> = _screenWantsAnItem

    private val _pictureStalls = MutableSharedFlow<PictureStall>(extraBufferCapacity = 1)
    override val pictureStalls: Flow<PictureStall> = _pictureStalls

    override fun pictureStallHandled(stepped: Boolean) {
        withController {
            it.sendCustomCommand(
                SessionCommand(ACTION_PICTURE_HANDLED, Bundle.EMPTY),
                bundleOf(EXTRA_PICTURE_STEPPED to stepped),
            )
        }
    }

    private val _nearbyDeviceName = MutableStateFlow<String?>(null)
    override val nearbyDeviceName: StateFlow<String?> = _nearbyDeviceName
    private val _nearbyConnection = MutableStateFlow<NearbyConnection?>(null)
    override val nearbyConnection: StateFlow<NearbyConnection?> = _nearbyConnection
    private val _nearbyMiss = MutableStateFlow<NearbyMiss?>(null)
    override val nearbyMiss: StateFlow<NearbyMiss?> = _nearbyMiss
    private val gone = GoneDevices(SystemClock::elapsedRealtime)
    override val wentAway: StateFlow<WentAway?> get() = gone.last
    private val _nearbyProblem = MutableStateFlow<String?>(null)
    override val nearbyProblem: StateFlow<String?> = _nearbyProblem

    @Volatile
    private var nearbyVolumePercent: Int? = null
    private val nearbyRefusals = RisingCount()

    @OptIn(markerClass = [UnstableApi::class])
    override fun connectNearby(device: DiscoveredDevice, credentials: HapCredentials?, requestItemIfIdle: Boolean) {
        Diag.log(
            "nearby-cast",
            "dewidebug connectNearby \"${device.name}\" (${device.protocol} ${device.host}:${device.port}) " +
                "hasCreds=${credentials != null} requestItemIfIdle=$requestItemIfIdle",
        )
        withController {
            it.sendCustomCommand(
                SessionCommand(NearbyCastSession.ACTION_NEARBY_CONNECT, Bundle.EMPTY),
                NearbyCommandWire.toBundle(device, credentials, requestItemIfIdle),
            )
        }
    }

    @OptIn(markerClass = [UnstableApi::class])
    override fun disconnectNearby() {
        Diag.log("nearby-cast", "dewidebug disconnectNearby requested")
        withController {
            it.sendCustomCommand(SessionCommand(NearbyCastSession.ACTION_NEARBY_DISCONNECT, Bundle.EMPTY), Bundle.EMPTY)
        }
    }

    @OptIn(markerClass = [UnstableApi::class])
    override fun abandonNearbyConnect(why: String) {
        withController {
            it.sendCustomCommand(
                SessionCommand(NearbyCastSession.ACTION_NEARBY_ABANDON, Bundle.EMPTY),
                bundleOf(NearbyCastSession.EXTRA_NEARBY_WHY to why),
            )
        }
    }

    @OptIn(markerClass = [UnstableApi::class])
    override fun setNearbyVolume(percent: Int) {
        val clamped = percent.coerceIn(0, MAX_NEARBY_VOLUME)
        nearbyVolumePercent = clamped
        withController {
            it.sendCustomCommand(
                SessionCommand(NearbyCastSession.ACTION_NEARBY_VOLUME, Bundle.EMPTY),
                bundleOf(NearbyCastSession.EXTRA_NEARBY_VOLUME_PERCENT to clamped),
            )
            _state.value = it.currentPlaybackState()
        }
    }

    @OptIn(markerClass = [UnstableApi::class])
    override fun chooseNearbySound(choice: SoundSent) {
        Diag.log("nearby-cast", "dewidebug the sound goes as $choice, chosen on the card")
        withController {
            it.sendCustomCommand(
                SessionCommand(NearbyCastSession.ACTION_NEARBY_SOUND, Bundle.EMPTY),
                bundleOf(NearbyCastSession.EXTRA_NEARBY_SOUND_CHOICE to choice.name),
            )
        }
    }

    override fun refreshScreenPage() {
        Diag.log(
            "screen",
            "asking the service to refresh the PC screen page address (asked on ${Thread.currentThread().name})"
        )
        mainThread.post {
            withController { it.sendCustomCommand(SessionCommand(ACTION_SCREEN_REFRESH, Bundle.EMPTY), Bundle.EMPTY) }
        }
    }

    override fun playOnScreen(screenId: String?) {
        Diag.log("screen", if (screenId == null) "back to the phone" else "play on screen $screenId")
        withController {
            it.sendCustomCommand(
                SessionCommand(ACTION_PLAY_ON_SCREEN, Bundle.EMPTY),
                bundleOf(EXTRA_SCREEN_ID to screenId)
            )
        }
    }

    override fun showPictureOnScreen(screenId: String, picturePath: String, title: String) {
        Diag.log("screen", "show a picture on screen $screenId: $title")
        withController {
            it.sendCustomCommand(
                SessionCommand(ACTION_SHOW_PICTURE_ON_SCREEN, Bundle.EMPTY),
                bundleOf(EXTRA_SCREEN_ID to screenId, EXTRA_PICTURE_PATH to picturePath, EXTRA_PICTURE_TITLE to title)
            )
        }
    }

    override suspend fun sharePhoneFile(path: String): String? {
        val shared = withTimeoutOrNull(SHARE_FILE_WAIT_MS) {
            suspendCancellableCoroutine { waiting ->
                withController { connected ->
                    val answer = connected.sendCustomCommand(
                        SessionCommand(ACTION_SHARE_FILE, Bundle.EMPTY),
                        bundleOf(EXTRA_FILE_PATH to path),
                    )
                    answer.addListener(
                        {
                            val url = runCatching { answer.get().extras.getString(EXTRA_SHARED_URL) }
                                .onFailure {
                                    Diag.warn(
                                        "playback",
                                        "dewidebug share a file: no answer (${it.message})"
                                    )
                                }
                                .getOrNull()
                            if (waiting.isActive) waiting.resume(url)
                        },
                        MoreExecutors.directExecutor(),
                    )
                }
            }
        }
        Diag.log(
            "playback",
            "dewidebug share a file: ${File(path).name} -> ${if (shared != null) "an address" else "no address"}" +
                if (shared == null) " (waited at most ${SHARE_FILE_WAIT_MS}ms)" else "",
        )
        return shared
    }

    override fun clearScreen(screenId: String) {
        Diag.log("screen", "clear screen $screenId")
        withController {
            it.sendCustomCommand(
                SessionCommand(ACTION_CLEAR_SCREEN, Bundle.EMPTY),
                bundleOf(EXTRA_SCREEN_ID to screenId)
            )
        }
    }

    override val streamFailures: Flow<StreamFailure> = _streamFailures.asSharedFlow()

    override val events: Flow<PlaybackEvent> = _events.asSharedFlow()

    private val _switchRequests = MutableSharedFlow<String>(extraBufferCapacity = EVENT_BUFFER)
    override val switchRequests: Flow<String> = _switchRequests.asSharedFlow()
    private val _skipRequests = MutableSharedFlow<SkipDirection>(extraBufferCapacity = EVENT_BUFFER)
    override val skipRequests: Flow<SkipDirection> = _skipRequests.asSharedFlow()
    private val _itemActionRequests = MutableSharedFlow<ItemActionRequest>(extraBufferCapacity = EVENT_BUFFER)
    override val itemActionRequests: Flow<ItemActionRequest> = _itemActionRequests.asSharedFlow()

    private var controller: MediaController? = null
    override val player: Player? get() = controller
    private val pendingCommands = mutableListOf<(MediaController) -> Unit>()
    private var itemContext: ItemContext = ItemContext.NONE
    private var requestedContext: ItemContext = ItemContext.NONE
    private val captions = CaptionPreference(captionStore)
    private val loudness: PlayerLoudness = PlayerLoudness(::applyLoudness)

    @Volatile
    private var castDeviceName: String? = null

    @Volatile
    private var castRefused: Map<String, String> = emptyMap()
    private var picturePark = false
    private val sendings = SendingsHeard()
    private val castLoad = CastLoadHold<Media3MediaItem>(SystemClock::elapsedRealtime)
    private val named = NamedByTotum(casting = { castDeviceName != null }, sentLast = { castLoad.unnamed() })
    private val holdTimer = android.os.Handler(android.os.Looper.getMainLooper())

    @Volatile
    private var castSentHeights: Map<String, Int> = emptyMap()

    /** The rate the user chose. The player's own rate is not it — see [applyUserSpeed]. */
    private var userSpeed: Float = 1f
    private var playGeneration = 0

    /** The person's skip-silence choice; [tuning] says what the item playing actually uses. */
    private var skipSilence = false
    private var tuning = ItemTuning(speed = 1f, skipSilence = false, keepsChanges = true)
    private val endWatch = ItemEndWatch()
    private val resumeRewind = ResumeRewind(::carryOnIfWatchedElsewhere, SystemClock::elapsedRealtime)
    private val lengthKnownStart = LengthKnownStart()
    private val startLatency = StartLatency()
    private var volumeBoost = VolumeBoost.OFF
    private var ticksSinceSave = 0
    private var ticksSinceMemory = 0

    init {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).setListener(switchListener()).buildAsync()
        future.addListener(
            {
                val connected = future.get()
                controller = connected
                val pageKnown = connected.sessionExtras.getString(CastStatus.EXTRA_SCREEN_PAGE) != null
                Diag.log("cast", "connected: reading the session's starting extras (screen page known=$pageKnown)")
                applySessionExtras(connected, connected.sessionExtras)
                // The stored rate, before anything is played. Without this the speed button reads
                // 1x on a cold start until the first play() lands — the app appearing to have
                // forgotten a setting it had not.
                scope.launch {
                    userSpeed = speedStore.speed().coerceIn(MIN_SPEED, MAX_SPEED)
                    skipSilence = speedStore.skipSilence()
                    Diag.log(
                        "playback",
                        "saved choices on connect: ${userSpeed}x, skip-silence ${if (skipSilence) "on" else "off"}"
                    )
                }
                scope.launch { silenceMode.collect { mode -> applySilenceMode(connected, mode) } }
                // Observation is a separate listener from state mapping, so a logging
                // change can never affect what the UI sees.
                connected.addListener(PlaybackDiagnostics(player = { controller }))
                connected.addListener(
                    NoTracksWatch(
                        player = { controller },
                        later = { delayMs, action -> mainThread.postDelayed(action, delayMs) },
                        report = { _events.tryEmit(it) },
                    ),
                )
                connected.addListener(
                    SoundDecoderWatch(player = { controller }, report = { _events.tryEmit(it) }),
                )
                connected.addListener(
                    PictureDecoderWatch(player = { controller }, report = { _events.tryEmit(it) }),
                )
                remoteEnd.onEnded = { ended -> announceEnd("the receiver dropped it", ended) }
                connected.addListener(remoteEnd)
                connected.currentMediaItem?.mediaId?.ifBlank { null }?.takeIf { !connected.playWhenReady }?.let {
                    val at = connected.currentPosition
                    Diag.log("playback", "connected with $it already loaded and paused at ${at}ms")
                    resumeRewind.reopenedPausedOn(it)
                }
                connected.addListener(
                    ResumeRewindListener({ controller }, resumeRewind, ::rewindOnTheService, ::namedId) {
                        ResumeFacts(talk = tuning.keepsChanges, live = false, enabled = rewindOnResume.value)
                    },
                )
                connected.addListener(
                    object : Player.Listener {
                        /*
                         * Reaching the end IS "played" — the ground truth, rather than the
                         * position heuristic in the progress store, which needs a known
                         * duration and so could never mark a live or duration-less item
                         * played at all.
                         */
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState != Player.STATE_ENDED) return
                            val id = namedId(connected) ?: run {
                                Diag.log(
                                    "playback",
                                    "the player reports an end, but nothing names the item " +
                                        "(${playerFacts(connected)}); no end counted",
                                )
                                return
                            }
                            val atMs = connected.currentPosition
                            val durationMs = connected.duration.takeIf { it > 0 }
                            val spurious = SpuriousEnd.reason(durationMs, atMs, sinceItemStartedMs())
                            if (spurious != null) {
                                Diag.warn(
                                    "playback",
                                    "ignored an end of $id: $spurious (${playerFacts(connected)}); nothing advances",
                                )
                                return
                            }
                            noteItemEnd(connected, ItemEndWatch.Reason.ENDED)
                            // The one place an end is turned into a fact. This callback fires on
                            // the TRANSITION into ENDED, so it is already the edge every watcher
                            // used to reconstruct for itself — including the second end of an
                            // item that has ended before, which is the case they got wrong.
                            announceEnd(
                                "the player reached its end",
                                PlaybackEvent.Ended(MediaItemId(id), atMs, durationMs),
                            )
                        }

                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            playingNow.changed(isPlaying)
                            if (!isPlaying) return
                            val id = connected.currentMediaItem?.mediaId?.ifBlank { null } ?: return
                            startLatency.playing(id)?.let { Diag.log("latency", it) }
                        }

                        override fun onRenderedFirstFrame() {
                            val id = connected.currentMediaItem?.mediaId?.ifBlank { null } ?: return
                            startLatency.firstFrame(id)?.let { Diag.log("latency", it) }
                        }

                        @OptIn(markerClass = [UnstableApi::class])
                        override fun onPlayerError(error: PlaybackException) {
                            val local = connected.currentMediaItem?.localConfiguration?.uri?.scheme == "file"
                            val known = connected.soundOnlyRanOut(error)
                            val reason = known ?: error.recoverableReason(playingLocalFile = local) ?: run {
                                // Said out loud: an unrecoverable error used to leave no
                                // trace here at all, so "playback stopped and nothing in
                                // the trail explains it" was a real state.
                                Diag.warn("playback", "player error with no recovery for it", error)
                                announceCouldNotPlay(connected, error)
                                return
                            }
                            val id = connected.currentMediaItem?.mediaId?.ifBlank { null } ?: return
                            val at = connected.currentPosition
                            if (nextInLine.disarm("the player failed on $id") != null) dropAfterCurrent(connected)
                            Diag.log("playback", "stream failed at ${at}ms — $reason")
                            _streamFailures.tryEmit(
                                StreamFailure(MediaItemId(id), at, reason, error.isSabrPrematureEnd()),
                            )
                        }

                        /**
                         * A seek is a DECISION about where this item is, so it is written down at
                         * once rather than waiting for the next five-second tick or a pause.
                         *
                         * Report 0.1.496: Dewi rewound to the start and tapped another queue row
                         * about four seconds later, so no tick and no pause ever fired — the store
                         * still held a position from a minute and a half earlier, and several
                         * resumes read `local=none` outright. Every seek route lands here (the
                         * scrubber, the 10s/30s buttons, a chapter tap, the notification, a
                         * SponsorBlock skip), which is why it is one listener and not five callers.
                         */
                        override fun onPositionDiscontinuity(
                            oldPosition: Player.PositionInfo,
                            newPosition: Player.PositionInfo,
                            reason: Int,
                        ) {
                            if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex) {
                                crossOver(connected, oldPosition, newPosition, reason)
                                return
                            }
                            if (reason != Player.DISCONTINUITY_REASON_SEEK) return
                            // A seek that changes item reports the NEW item at its start, so
                            // saving here would move the item just jumped to back to zero. The
                            // timeline holds a second item only while one is armed (ADR 20), and
                            // that change of item is the crossover handled above.
                            if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex) return
                            ticksSinceSave = 0
                            saveProgress(connected, Chosen.BY_SEEKING)
                        }

                        override fun onEvents(player: Player, events: Player.Events) {
                            if (events.containsAny(
                                    Player.EVENT_VIDEO_SIZE_CHANGED,
                                    Player.EVENT_TRACKS_CHANGED,
                                )
                            ) {
                                Diag.log(
                                    "playback",
                                    "video size=${player.videoSize.width}x${player.videoSize.height} " +
                                        "hasVideo=${player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)} " +
                                        "pictureTrack=${player.currentTracks.containsType(C.TRACK_TYPE_VIDEO)}",
                                )
                            }
                            connected.duration.takeIf { it > 0 }?.let { lastDurationMs = it }
                            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                                lengthKnownStart.forget()
                                applySubtitleLanguage(connected)
                            }
                            goWhereThePersonJumped(connected)
                            startOnceLengthKnown(connected)
                            _state.value = connected.currentPlaybackState()
                        }
                    },
                )
                pendingCommands.forEach { it(connected) }
                pendingCommands.clear()
                startPositionTicker(connected)
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    override fun play(
        item: MediaItem,
        kind: MediaKind,
        skipSegments: List<SkipSegment>,
        localPath: String?,
        audioUrl: HttpUrl?,
        subtitles: List<SubtitleTrack>,
        startPositionMs: Long,
        audioOnly: Boolean,
        videoLadder: List<VideoRung>,
        pinnedPicture: PictureRung?,
        picture: Picture,
    ) {
        val uri = localPath?.let { File(it).toURI().toString() }
            ?: requireNotNull(item.mediaUrl) { "MediaItem ${item.id.value} has no mediaUrl" }.value
        // WHAT is actually being played, which nothing recorded before. The queue stores the
        // stable watch URL, so a report could say a video was played and never say from
        // where — and an HLS URL with no HLS extractor bundled died instantly with only an
        // ExoPlayer ClassNotFoundException in logcat to show for it (0.1.230, found on the
        // emulator 2026-07-31). Signature and expiry parameters are dropped: they are long,
        // secret, and never the answer. The ROUTE is decided here, from the uri, and carried in the
        // line — see routeOf, which exists because working it out afterwards was wrong four times.
        val startPaused = heldPaused == item.id
        if (startPaused) {
            heldPaused = null
            Diag.log("playback", "${item.id.value} starts paused: it was paused while being re-fetched")
        }
        val mergedAudio = audioUrl?.let { " + audio ${it.value.forLog()}" }.orEmpty()
        val route = routeOf(uri, localPath != null)
        PlayRoutes.record(item.id.value, route)
        Diag.log("playback", playBreadcrumb(item.id.value, uri.forLog(), mergedAudio, route))
        onPlay(item, kind)
        // Each play() claims a generation; only the latest one commits its state and
        // media item. Guards against two quick play() calls (double-tap, queue
        // auto-advance) whose async loads resume out of order and would otherwise
        // leave the player on one item with another's source/segments/chapters.
        val generation = ++playGeneration
        val inLine = whatThePlayerIsOn(item.id.value, uri, audioUrl, startPositionMs)
        requestedContext = ItemContext.of(item, kind, skipSegments, subtitles).asPutInLine(inLine)
        val captions = requestedContext.subtitles
        val media3Item = media3ItemFor(item, kind, uri, audioUrl, captions, 0, audioOnly, pinnedPicture, picture)
            .withLadder(videoLadder)
        jumps.began(item.id)
        // Resume where this item was left (both pillars). Fetched first so we
        // can hand the start position straight to the player — no jump from 0.
        scope.launch {
            val (tuned, chosen, boost) = jumps.untilTheStart(item.id) { readForTheStart(item, uri, startPositionMs) }
            withController { controller ->
                val jump = jumps.of(item.id)
                jumps.ended(item.id)
                // A newer play() superseded this one while we were loading — drop it,
                // so its media item and state never clobber the current item.
                if (generation != playGeneration) return@withController
                if (inLine != null && controller.currentMediaItem?.mediaId == item.id.value) {
                    itemContext = requestedContext
                    applyChoices(controller, tuned, boost, audioOnly, item.id.value)
                    if (startPaused) controller.pause()
                    _state.value = controller.currentPlaybackState()
                    return@withController
                }
                nextInLine.forgetOnRebuild(item.id.value)
                val start = startAfter(jump, startPositionMs, LocalManifests.isLive(uri), chosen)
                noteForTheRewind(item.id.value, placeIsGiven = startPositionMs > 0 || jump != null)
                Diag.log("playback", "${item.id.value} starts at ${start.positionMs}ms: ${start.why}")
                saveOutgoingPlace(controller, item.id.value)
                noteItemEnd(controller, ItemEndWatch.Reason.REPLACED)
                whileItOpens.areOver()
                becameCurrent(requestedContext)
                askTheReceiver(controller, item.id.value, media3Item, start.positionMs)
                controller.setMediaItem(media3Item, start.positionMs)
                applyChoices(controller, tuned, boost, audioOnly, item.id.value)
                controller.prepare()
                if (startPaused) controller.pause() else controller.play()
            }
        }
    }

    private data class ReadForTheStart(val tuned: ItemTuning, val chosen: StartChoice, val boost: VolumeBoost)

    // An explicit position wins: a re-resolved stream knows exactly where the dead
    // one stopped, which is finer-grained than the periodically-saved progress.
    private suspend fun readForTheStart(item: MediaItem, uri: String, startPositionMs: Long): ReadForTheStart {
        val tuned = tuningFor(item.contentKind, PlaybackChoices(speedStore.speed(), skipSilence))
        val chosen = when {
            LocalManifests.isLive(uri) -> StartChoice(
                0,
                "live: from the edge of the stream, never a kept place (asked ${startPositionMs}ms)",
            )
            startPositionMs > 0 ->
                StartChoice(startPositionMs, "an explicit start (a re-fetch keeps its place), not rewound")
            else -> startChoiceFor(item, tuned)
        }
        logTuning(item, tuned)
        return ReadForTheStart(tuned, chosen, boostStore.boost())
    }

    private fun noteForTheRewind(id: String, placeIsGiven: Boolean) =
        if (placeIsGiven) resumeRewind.replacedBy(id) else resumeRewind.forget()

    private fun goWhereThePersonJumped(player: Player) {
        val id = namedId(player)
        val takesJumps = player.isCurrentMediaItemSeekable && !player.isCurrentMediaItemLive
        // The session may tell what the player takes a moment after it told that the item has opened.
        val isOpen = !player.currentTimeline.isEmpty && !player.hasNotLoaded &&
            (!takesJumps || player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        val toMs = whileItOpens.dueIn(id?.let(::MediaItemId), isOpen) ?: return
        if (!takesJumps) {
            Diag.log("seek", "$id has opened, and nobody can jump in it, so it does not go to ${toMs}ms")
            return
        }
        Diag.log("seek", "$id has opened, so it goes to ${toMs}ms, where the person jumped to while it opened")
        id?.let(lengthKnownStart::placeIsChosen)
        player.seekTo(toMs.coerceAtMost(player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
    }

    private fun startOnceLengthKnown(player: Player) {
        val id = player.currentMediaItem?.mediaId?.ifBlank { null } ?: return
        val duration = player.duration.takeIf { it > 0 }
        val position = player.currentPosition
        if (!lengthKnownStart.shouldAsk(id, duration, position)) return
        scope.launch {
            val start = progressStore.startOnceLengthKnown(MediaItemId(id), duration ?: return@launch) ?: return@launch
            if (player.currentMediaItem?.mediaId != id) {
                Diag.log("playback", "$id: its start once the length was known (${start}ms) came after it was replaced")
                return@launch
            }
            Diag.log(
                "playback",
                "$id: its length is now known (${duration}ms), so it moves to ${start}ms from ${position}ms"
            )
            player.seekTo(start)
        }
    }

    private suspend fun startChoiceFor(item: MediaItem, tuned: ItemTuning): StartChoice =
        startChoiceFor(
            item,
            tuned,
            progressStore,
            rewindOnResume.value,
            item.showKey()?.let { sourceSkips.value[it] },
            wallClock(),
        )

    // Re-applied on EVERY item, and told to the service too: the rate the user chose
    // is a promise that has to survive the queue moving on (Dewi, 2026-08-09).
    private fun applyChoices(
        controller: MediaController,
        tuned: ItemTuning,
        boost: VolumeBoost,
        audioOnly: Boolean,
        itemId: String,
    ) {
        tuning = tuned
        applyUserSpeed(controller, tuned.speed)
        sendSkipSilence(controller, tuned.skipSilence, itemId)
        val tailEnds = silentTailEnds.value && tuned.silentTailEnds
        controller.sendCustomCommand(
            SessionCommand(ACTION_SILENT_TAIL, Bundle.EMPTY),
            bundleOf(EXTRA_SKIP_SILENCE_ENABLED to tailEnds),
        )
        applySilenceMode(controller, silenceMode.value)
        applySubtitleLanguage(controller, audioOnly, itemId)
        if (boost != volumeBoost) setVolumeBoost(boost) else sendBoost(controller)
    }

    /**
     * Asked as the play begins, not once it has loaded: only the first play after a crossover is the queue that follows
     * the player. The next one is a rescue, also when it starts from 0 ms, and that needs the item built again.
     */
    private fun whatThePlayerIsOn(id: String, uri: String, audioUrl: HttpUrl?, startMs: Long): ItemContext? =
        if (startMs <= 0) nextInLine.adopt(id, uri, audioUrl?.value) else null

    private fun Media3MediaItem.withLadder(ladder: List<VideoRung>): Media3MediaItem {
        if (ladder.isEmpty()) return this
        val extras = Bundle(requestMetadata.extras ?: Bundle()).apply {
            putStringArrayList(
                EXTRA_VIDEO_LADDER,
                ArrayList(ladder.map(CastLadderLines::encode)),
            )
        }
        return buildUpon().setRequestMetadata(requestMetadata.buildUpon().setExtras(extras).build()).build()
    }

    private fun media3ItemFor(
        item: MediaItem,
        kind: MediaKind,
        uri: String,
        audioUrl: HttpUrl?,
        subtitles: List<SubtitleTrack>,
        startMs: Long = 0,
        audioOnly: Boolean = false,
        pinnedPicture: PictureRung? = null,
        picture: Picture = Picture.UNKNOWN,
    ): Media3MediaItem {
        // A separate audio track (higher-than-muxed qualities) rides along in
        // the request metadata; the service merges it with the video-only URI.
        val extras = Bundle().apply {
            putBoolean(EXTRA_AUDIO_ONLY, audioOnly)
            putPicture(picture)
            PicturePinning.encode(pinnedPicture)?.let { putString(EXTRA_PICTURE_PIN, it) }
            putCaptions(CaptionsChosen(captions.languageFor(), SystemClock.elapsedRealtime()))
            putBoolean(EXTRA_SKIP_SILENCE, skipsSilence(item.contentKind, userSpeed, skipSilence))
            audioUrl?.let { putString(EXTRA_AUDIO_URL, it.value) }
            if (startMs > 0) putLong(EXTRA_START_MS, startMs)
        }
        val requestMetadata = Media3MediaItem.RequestMetadata.Builder()
            .setExtras(extras.takeUnless { it.isEmpty })
            .build()
        return Media3MediaItem.Builder()
            .setMediaId(item.id.value)
            .setUri(uri)
            .setRequestMetadata(requestMetadata)
            // Side-loaded text tracks. DefaultMediaSourceFactory turns these into text
            // sources itself, and the service's audio-merging wrapper delegates to it, so
            // captions survive the higher-quality video+audio merge rather than being
            // dropped by it.
            .setSubtitleConfigurations(subtitles.map { it.toSubtitleConfiguration() })
            .also { describeSubtitles(item, subtitles) }
            .setMediaMetadata(metadataFor(item, kind))
            .build()
    }

    private fun rewindOnTheService(player: Player, positionMs: Long) {
        val session = player as? MediaController ?: return player.seekTo(positionMs)
        session.sendCustomCommand(
            SessionCommand(ACTION_REWIND_TO, Bundle.EMPTY),
            bundleOf(EXTRA_REWIND_TO_MS to positionMs)
        )
    }

    private fun carryOnIfWatchedElsewhere(itemId: String, positionMs: Long, pausedMs: Long?) {
        if (itemId.isBlank()) {
            Diag.log(
                "playback",
                "dewidebug not asking where else it was watched: no item id [resumed at ${positionMs}ms, " +
                    "${pausedMs?.let { "paused ${it}ms" } ?: "app reopened on it"}]",
            )
            return
        }
        val id = MediaItemId(itemId)
        scope.launch {
            val target = progressStore.watchedFurtherElsewhereMs(id, positionMs, pausedMs)
            if (target == null) {
                Diag.log("playback", "$itemId resumed at ${positionMs}ms: nowhere else was it watched further")
                return@launch
            }
            withController { controller ->
                val nowId = namedId(controller)
                val at = controller.currentPosition
                if (nowId != itemId || at >= target) {
                    Diag.log(
                        "playback",
                        "$itemId: not carried on to ${target}ms [now=$nowId at=${at}ms, resumed at ${positionMs}ms]",
                    )
                    return@withController
                }
                Diag.log(
                    "playback",
                    "$itemId carried on to ${target}ms from ${at}ms: watched further elsewhere " +
                        "[resumed at ${positionMs}ms, ${pausedMs?.let { "paused ${it}ms" } ?: "app reopened on it"}]",
                )
                controller.seekTo(target)
                _events.tryEmit(PlaybackEvent.CarriedOn(id, at, target))
            }
        }
    }

    @Volatile
    private var heldPaused: MediaItemId? = null

    override fun holdPausedForNextPlay(itemId: MediaItemId?) {
        heldPaused = itemId
    }

    override val jumps: JumpsDuringRestarts = JumpsDuringRestarts()
    private val whileItOpens = JumpsWhileItOpens(jumps)

    /**
     * Before each seek that a person asked for; Totum's own, past a segment say, do not come here. The place is worked
     * out and not read back: a [MediaController] sent to the place it was last told of still gives the one before.
     * An item that has not opened refuses the jump, so it goes there when it has, or with its next start.
     */
    private fun MediaController.personJumps(command: Int, toMs: Long) {
        val id = namedId(this)?.let(::MediaItemId) ?: return
        val placeMs = toMs.coerceIn(0, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        when {
            isCommandAvailable(command) -> {
                whileItOpens.areOver()
                jumps.jumped(id, placeMs)
            }
            hasNotLoaded -> whileItOpens.refused(id, placeMs)
        }
    }

    /** The player's place, or the jump that it could not follow yet. */
    private fun MediaController.placeNow(): Long {
        val jump = namedId(this)?.let { jumps.of(MediaItemId(it)) }?.takeIf { hasNotLoaded }
        return jump?.toMs ?: currentPosition.coerceAtLeast(0)
    }

    override fun togglePlayPause() {
        val asker = requestedFrom(this::class.java.name)
        withController {
            val plays = shouldPauseOnToggle(
                playWhenReady = it.playWhenReady,
                playbackState = it.playbackState,
                waitsHere = gone.waits.holds(it.currentMediaItem?.mediaId),
            )
            if (plays) pauseNow(it, "toggle", asker) else playNow(it)
        }
    }

    override fun setPlaying(wanted: Boolean) {
        val asker = requestedFrom(this::class.java.name)
        withController {
            when {
                wanted -> playNow(it)
                it.playWhenReady -> pauseNow(it, "setPlaying(false)", asker)
            }
        }
    }

    private fun playNow(controller: MediaController) {
        gone.waits.isOver()
        if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
        controller.play()
    }

    private fun pauseNow(controller: MediaController, how: String, asker: String) {
        val remote = controller.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
        val itemId = controller.currentMediaItem?.mediaId ?: "none"
        Diag.log(
            "playback",
            "pause requested by the app via $how " +
                "[item=$itemId state=${controller.playbackState} isPlaying=${controller.isPlaying} " +
                "playWhenReady=${controller.playWhenReady} remote=$remote], from $asker",
        )
        controller.pause()
        saveProgress(controller)
    }

    override fun seekTo(positionMs: Long) {
        val caller = Thread.currentThread().stackTrace
            .dropWhile { it.className.startsWith("dalvik.") || it.className == Thread::class.java.name }
            .getOrNull(1)
            ?.let { "at ${it.className}.${it.methodName}(${it.fileName ?: "Unknown Source"}:${it.lineNumber})" }
        Diag.log("seek", "the app seeks to ${positionMs}ms [${caller ?: "caller unknown"}]")
        withController { controller ->
            resetSeekGuard.clear()
            controller.noteIfRefused(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, "a seek to ${positionMs}ms")
            val max = controller.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            controller.personJumps(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, positionMs)
            controller.seekTo(positionMs.coerceIn(0, max))
            _state.value = controller.currentPlaybackState()
        }
    }

    override fun resetToStart(itemId: MediaItemId) {
        withController { controller ->
            if (armedNext == itemId) {
                nextInLine.disarm("${itemId.value} was marked unplayed, and it was lined up at its old place")
                dropAfterCurrent(controller)
            }
            val currentId = controller.currentMediaItem?.mediaId?.ifBlank { null } ?: namedId(controller)
            if (currentId != itemId.value) return@withController
            val wasMs = controller.currentPosition
            val wasState = controller.playbackState
            controller.noteIfRefused(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, "a reset to the start")
            lastSave?.takeIf { it.first == itemId.value }?.second?.cancel()
            resetSeekGuard.arm(itemId.value)
            ticksSinceSave = 0
            resumeRewind.forget()
            segmentSkips.reset()
            if (wasState == Player.STATE_ENDED) controller.pause()
            controller.personJumps(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, 0)
            controller.seekTo(0L)
            _state.value = controller.currentPlaybackState()
            Diag.log(
                "playback",
                "dewidebug ${itemId.value} reset to 0ms after being marked unplayed " +
                    "[was=${wasMs}ms state=$wasState]",
            )
        }
    }

    override fun seekBackward() {
        withController {
            resetSeekGuard.clear()
            it.noteIfRefused(Player.COMMAND_SEEK_BACK, "seek back")
            it.personJumps(Player.COMMAND_SEEK_BACK, it.placeNow() - it.seekBackIncrement)
            it.seekBack()
            _state.value = it.currentPlaybackState()
        }
    }

    override fun seekForward() {
        withController {
            resetSeekGuard.clear()
            it.noteIfRefused(Player.COMMAND_SEEK_FORWARD, "seek forward")
            it.personJumps(Player.COMMAND_SEEK_FORWARD, it.placeNow() + it.seekForwardIncrement)
            it.seekForward()
            _state.value = it.currentPlaybackState()
        }
    }

    private fun MediaController.noteIfRefused(command: Int, what: String) {
        if (isCommandAvailable(command)) return
        Diag.log(
            "seek",
            "dewidebug the app asked for $what but the session's player refuses command $command " +
                "[remote=${deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE}, " +
                "item=${currentMediaItem?.mediaId}, positionMs=$currentPosition]",
        )
    }

    override fun setFadeLevel(level: Float): Unit = loudness.fadeTo(level)

    override fun lowerForASound(): AutoCloseable = loudness.lower()

    private fun applyLoudness() {
        withController { it.volume = loudness.level }
    }

    override fun setCastVolume(fraction: Float) {
        if (_nearbyDeviceName.value != null) {
            setNearbyVolume(Math.round(fraction.coerceIn(0f, 1f) * MAX_NEARBY_VOLUME))
            return
        }
        withController { controller ->
            val remote = controller.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
            val max = controller.deviceInfo.maxVolume
            when {
                !remote -> Diag.log("cast", "dewidebug TV volume asked at $fraction, but nothing is cast; ignored")
                !controller.isCommandAvailable(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS) || max <= 0 ->
                    Diag.log("cast", "dewidebug TV volume asked at $fraction; the TV offers no volume (max=$max)")
                else -> {
                    val level = CastVolume.levelFor(fraction, max)
                    if (level != controller.deviceVolume) {
                        Diag.log(
                            "cast",
                            "dewidebug TV volume asked at $fraction: ${controller.deviceVolume} -> $level of $max",
                        )
                        controller.setDeviceVolume(level, 0)
                        _state.value = controller.currentPlaybackState()
                    }
                }
            }
        }
    }

    override fun setSpeed(speed: Float) {
        val clamped = applySpeed(speed)
        if (tuning.keepsChanges) {
            scope.launch { speedStore.save(clamped) }
        } else {
            Diag.log(
                "playback",
                "speed ${clamped}x for this item only; music and live do not change the saved speed",
            )
        }
    }

    override fun setSpeedForNow(speed: Float) {
        val clamped = applySpeed(speed)
        Diag.log("playback", "speed ${clamped}x for now only; the saved speed is left as it was")
    }

    private fun applySpeed(speed: Float): Float {
        val clamped = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        withController {
            applyUserSpeed(it, clamped)
            _state.value = it.currentPlaybackState()
        }
        tuning = tuning.copy(speed = clamped)
        return clamped
    }

    /**
     * Sets the rate AND tells the service it was the user's.
     *
     * Both halves matter. The player's own rate is not a reliable record of what was asked for —
     * skip-silence used to race through dead air by raising it — so the service used to guess, and
     * ignored the guess while racing. A rate chosen during a silent stretch was therefore dropped
     * on the floor, and speech puts silence between sentences every few seconds.
     */
    private fun applyUserSpeed(controller: MediaController, speed: Float) {
        userSpeed = speed
        controller.setPlaybackSpeed(speed)
        controller.sendCustomCommand(
            SessionCommand(ACTION_USER_SPEED, Bundle.EMPTY),
            bundleOf(EXTRA_USER_SPEED to speed),
        )
    }

    private fun applySilenceMode(controller: MediaController, mode: SilenceMode) {
        controller.sendCustomCommand(
            SessionCommand(ACTION_SILENCE_MODE, Bundle.EMPTY),
            bundleOf(EXTRA_SILENCE_MODE to mode.name)
        )
    }

    override fun preloadNext(itemId: MediaItemId, url: HttpUrl, audioUrl: HttpUrl?, subtitles: List<SubtitleTrack>) {
        withController {
            it.sendCustomCommand(
                SessionCommand(ACTION_PRELOAD_NEXT, Bundle.EMPTY),
                bundleOf(
                    EXTRA_PRELOAD_URI to url.value,
                    // The identity the service releases on. See PlaybackController.preloadNext.
                    EXTRA_PRELOAD_ITEM_ID to itemId.value,
                    EXTRA_PRELOAD_AUDIO_URI to audioUrl?.value,
                    EXTRA_PRELOAD_SUBTITLES to ArrayList(subtitles.map { track -> track.toBundle() }),
                ),
            )
        }
    }

    private val nextInLine = NextInLine()

    override val armedNext: MediaItemId? get() = nextInLine.armed?.context?.id?.let(::MediaItemId)

    override fun armNext(
        item: MediaItem,
        kind: MediaKind,
        skipSegments: List<SkipSegment>,
        localPath: String?,
        audioUrl: HttpUrl?,
        subtitles: List<SubtitleTrack>,
        audioOnly: Boolean,
        pinnedPicture: PictureRung?,
        picture: Picture,
    ) {
        val uri = localPath?.let { File(it).toURI().toString() } ?: item.mediaUrl?.value ?: run {
            Diag.warn("gapless", "not arming ${item.id.value}: it has nothing to play from")
            return
        }
        val behind = itemContext.id
        scope.launch {
            val start =
                startChoiceFor(item, tuningFor(item.contentKind, PlaybackChoices(speedStore.speed(), skipSilence)))
            Diag.log("gapless", "${item.id.value} would start at ${start.positionMs}ms if armed: ${start.why}")
            val startMs = start.positionMs
            val media3Item =
                media3ItemFor(item, kind, uri, audioUrl, subtitles, startMs, audioOnly, pinnedPicture, picture)
            withController { controller ->
                val playing = controller.currentMediaItem?.mediaId
                when {
                    playing == null -> Diag.log("gapless", "not arming ${item.id.value}: nothing is playing")
                    playing != behind || itemContext.id != behind -> Diag.log(
                        "gapless",
                        "not arming ${item.id.value}: it was meant to follow $behind, but the player is on $playing",
                    )
                    playing == item.id.value -> Diag.log(
                        "gapless",
                        "not arming ${item.id.value}: it is the one playing"
                    )
                    else -> {
                        dropAfterCurrent(controller)
                        controller.addMediaItem(media3Item)
                        val context = ItemContext.of(item, kind, skipSegments, subtitles)
                        nextInLine.arm(NextInLine.Armed(context, uri, audioUrl?.value))
                        Diag.log("gapless", "${item.id.value} waits behind $playing, starting at ${startMs}ms")
                        Diag.log(
                            "gapless",
                            "dewidebug armed ${item.id.value}: media3 item " +
                                "title=${media3Item.mediaMetadata.title.quoted()} " +
                                "artwork=${media3Item.mediaMetadata.artworkUri ?: "none"} " +
                                "[queue row title=\"${item.title}\" thumbnail=${item.thumbnailUrl?.value ?: "none"}]",
                        )
                    }
                }
            }
        }
    }

    override fun disarmNext(reason: String) {
        withController { controller -> if (nextInLine.disarm(reason) != null) dropAfterCurrent(controller) }
    }

    private fun dropAfterCurrent(controller: MediaController) {
        val after = controller.currentMediaItemIndex + 1
        if (controller.mediaItemCount > after) controller.removeMediaItems(after, controller.mediaItemCount)
    }

    private var lastDurationMs: Long? = null

    @OptIn(markerClass = [UnstableApi::class])
    private fun crossOver(
        controller: MediaController,
        old: Player.PositionInfo,
        new: Player.PositionInfo,
        reason: Int,
    ) {
        if (new.mediaItem?.mediaId == itemContext.id) return
        val next = nextInLine.crossedTo(new.mediaItem?.mediaId) ?: run {
            Diag.warn(
                "gapless",
                "the player moved from ${old.mediaItem?.mediaId} to ${new.mediaItem?.mediaId} (reason $reason) " +
                    "with nothing armed for it",
            )
            return
        }
        val from = itemContext.id
        val finished = remoteEnd.finishedOnTv(from, new.mediaItem?.mediaId)
            ?: (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
        noteItemEnd(
            controller,
            if (finished) ItemEndWatch.Reason.ENDED else ItemEndWatch.Reason.REPLACED,
            positionMs = old.positionMs,
            durationMs = lastDurationMs,
        )
        val atMs = old.positionMs.coerceAtLeast(0)
        val durationMs = lastDurationMs
        scope.launch {
            if (finished) {
                progressStore.setPlayed(MediaItemId(from), played = true)
            } else {
                progressStore.save(MediaItemId(from), atMs, durationMs, Chosen.BY_SEEKING)
            }
        }
        lastDurationMs = null
        becameCurrent(next.context)
        Vitals.add("playback.gaplessHandovers")
        val route = routeOf(next.uri, next.uri.startsWith("file:"))
        PlayRoutes.record(next.context.id, route)
        Diag.log(
            "gapless",
            "crossed from $from to ${next.context.id} at ${old.positionMs}ms " +
                "(${if (finished) "it ended" else "skipped to next"}) — nothing rebuilt [route=$route]",
        )
        val crossed = new.mediaItem?.mediaMetadata
        val current = controller.currentMediaItem?.mediaMetadata
        Diag.log(
            "gapless",
            "dewidebug crossover to ${next.context.id}: media3 item title=${crossed?.title.quoted()} " +
                "artwork=${crossed?.artworkUri ?: "none"}; the controller's current item says " +
                "title=${current?.title.quoted()} artwork=${current?.artworkUri ?: "none"}",
        )
        if (new.mediaItemIndex > 0) controller.removeMediaItems(0, new.mediaItemIndex)
        _events.tryEmit(PlaybackEvent.CrossedOver(MediaItemId(next.context.id), MediaItemId(from), finished))
    }

    override fun setVolumeBoost(boost: VolumeBoost) {
        volumeBoost = boost
        withController {
            sendBoost(it)
            _state.value = it.currentPlaybackState()
        }
        scope.launch { boostStore.save(boost) }
    }

    private fun sendBoost(controller: MediaController) {
        controller.sendCustomCommand(
            SessionCommand(ACTION_VOLUME_BOOST, Bundle.EMPTY),
            bundleOf(EXTRA_VOLUME_BOOST_LEVEL to volumeBoost.name),
        )
    }

    override fun showSwitchButton(to: Listening?) {
        withController {
            it.sendCustomCommand(
                SessionCommand(ACTION_SWITCH_BUTTON, Bundle.EMPTY),
                bundleOf(EXTRA_SWITCH_TO to to?.name)
            )
        }
    }

    override fun setPlaybackContext(context: PlaybackContext) {
        Diag.log("playback", "dewidebug telling the session: $context (connected=${controller != null})")
        withController {
            it.sendCustomCommand(SessionCommand(ACTION_PLAYBACK_CONTEXT, Bundle.EMPTY), context.toBundle())
        }
    }

    @Volatile
    private var playReason: Pair<String, PlayReason>? = null

    private val reasonsGiven = java.util.concurrent.atomic.AtomicInteger()

    override fun setPlayReason(itemId: MediaItemId, reason: PlayReason) {
        Diag.log("playback", "dewidebug why ${itemId.value} is playing: ${reason.describe()}")
        reasonsGiven.incrementAndGet()
        playReason = itemId.value to reason
        withController {
            if (it.currentMediaItem?.mediaId == itemId.value) _state.value = it.currentPlaybackState()
        }
    }

    private fun applySessionExtras(controller: MediaController, extras: Bundle) {
        castDeviceName = extras.getString(CastStatus.EXTRA_CAST_DEVICE)
        _castDevice.value = castDeviceName
        _playsOn.value = castDeviceName?.let {
            val way = extras.getString(CastStatus.EXTRA_CAST_WAY)
            PlaysOn(
                it,
                extras.getBoolean(CastStatus.EXTRA_CAST_SHOWS_PICTURES, true),
                SendWay.entries.firstOrNull { one -> one.name == way } ?: SendWay.UNKNOWN,
            )
        }
        val refused = extras.getBundle(CastStatus.EXTRA_CAST_REFUSED)
        castRefused = refused?.keySet()?.associateWith { refused.getString(it).orEmpty() }.orEmpty()
        val sent = extras.getBundle(CastStatus.EXTRA_CAST_SENT_HEIGHT)
        castSentHeights = sent?.keySet()?.associateWith { sent.getInt(it) }.orEmpty()
        sendings.take(extras.getStringArrayList(CastStatus.EXTRA_SENDINGS).orEmpty())
        val screens = extras.getBundle(CastStatus.EXTRA_SCREENS)
        _screens.value = ScreenTargets(
            present = screens?.keySet()?.map { ScreenTarget(it, screens.getString(it).orEmpty()) }.orEmpty(),
            pageUrl = extras.getString(CastStatus.EXTRA_SCREEN_PAGE),
            nearby = extras.nearbyScreen(),
        )
        applyNearbyExtras(extras)
        applyPictureExtras(extras)
        logCastStatus()
        applyGoneExtras(extras)
        _state.value = controller.currentPlaybackState()
    }

    /** A device that went away by itself, once. Its place is saved over any that was counted on since it was heard. */
    private fun applyGoneExtras(extras: Bundle) {
        val lost = gone.told(extras.wentAway(), extras.getInt(CastStatus.EXTRA_GONE_COUNT)) ?: return
        val lengthMs = lastDurationMs
        Diag.log("playback", "saving ${lost.itemId.value} at ${lost.atMs}ms: ${lost.device} went away by itself")
        scope.launch { progressStore.save(lost.itemId, lost.atMs, lengthMs, Chosen.BY_SEEKING) }
    }

    private fun applyPictureExtras(extras: Bundle) {
        val parked = extras.getBoolean(CastStatus.EXTRA_PICTURE_PARKED)
        if (parked == picturePark) return
        picturePark = parked
        Diag.log(
            "playback",
            "dewidebug the service says the picture is ${if (parked) "parked off" else "back on"}: " +
                "hasVideo stays true while it is parked, so the screen that would show it is still offered " +
                "[item=${controller?.currentMediaItem?.mediaId}]",
        )
    }

    private fun applyNearbyExtras(extras: Bundle) {
        _nearbyDeviceName.value = extras.getString(CastStatus.EXTRA_NEARBY_DEVICE)
        _nearbyConnection.value = extras.nearbyConnection()
        _nearbyProblem.value = extras.getString(CastStatus.EXTRA_NEARBY_PROBLEM)
        _nearbyMiss.value = extras.nearbyMiss()
        nearbyVolumePercent = extras.getInt(CastStatus.EXTRA_NEARBY_VOLUME, -1).takeIf { it >= 0 }
        extras.newRefusalThere(nearbyRefusals)?.let(_events::tryEmit)
    }

    private val castStatusLog = LogOnChange("cast")

    /** It comes every few seconds while a device plays, and only the volume is new. */
    private fun logCastStatus() {
        val status =
            "cast status: device=${castDeviceName ?: "none"} showsPictures=${_playsOn.value?.showsPictures} " +
                "nearby=${_nearbyDeviceName.value ?: "none"} " +
                "nearbyConnection=${_nearbyConnection.value?.count ?: "none"} " +
                "nearbyMiss=${_nearbyMiss.value?.count ?: "none"} " +
                "nearbyProblem=${_nearbyProblem.value ?: "none"} " +
                "refused=$castRefused sentHeights=$castSentHeights " +
                "screenPage=${_screens.value.pageUrl?.substringBefore('#') ?: "none"}"
        castStatusLog.log("status", status, "$status nearbyVol=${nearbyVolumePercent ?: "none"}")
    }

    @OptIn(UnstableApi::class)
    private fun switchListener() = object : MediaController.Listener {
        override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
            applySessionExtras(controller, extras)
        }

        override fun onCustomCommand(
            controller: MediaController,
            command: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (command.customAction == ACTION_SCREEN_WANTS_AN_ITEM) {
                Diag.log(
                    "screen",
                    "the PC screen wants something to play and the phone has nothing loaded; " +
                        "delivered=${_screenWantsAnItem.tryEmit(Unit)}",
                )
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (command.customAction == ACTION_PICTURE_STALLED) {
                val stall = PictureStall(
                    mediaId = args.getString(EXTRA_PICTURE_MEDIA_ID).orEmpty(),
                    idleMs = args.getLong(EXTRA_PICTURE_IDLE_MS),
                    why = args.getString(EXTRA_PICTURE_WHY).orEmpty(),
                    decoderSpeed = if (args.containsKey(EXTRA_PICTURE_DECODER_SPEED)) {
                        args.getFloat(EXTRA_PICTURE_DECODER_SPEED)
                    } else {
                        null
                    },
                )
                Diag.log(
                    "playback",
                    "dewidebug the service says ${stall.mediaId} has drawn no picture for ${stall.idleMs}ms " +
                        "(${stall.why}) [cause=${if (stall.decoderSpeed != null) "decoder" else "not the decoder"} " +
                        "speed=${stall.decoderSpeed ?: "n/a"}]; delivered=${_pictureStalls.tryEmit(stall)}",
                )
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (command.customAction == ACTION_JUMPED_OUTSIDE) {
                val id = args.getString(EXTRA_JUMPED_ITEM)?.ifBlank { null } ?: namedId(controller)
                id?.let { jumps.jumped(MediaItemId(it), args.getLong(EXTRA_JUMPED_TO_MS)) }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (command.customAction == ACTION_QUEUE_SKIP_REQUEST) {
                val direction = args.getString(EXTRA_SKIP_DIRECTION)
                    ?.let { name -> SkipDirection.entries.firstOrNull { it.name == name } }
                    ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                val from = args.getString(EXTRA_SKIP_FROM) ?: "the session"
                Diag.log(
                    "queue",
                    "queue $direction requested from $from; delivered=${_skipRequests.tryEmit(direction)}"
                )
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (command.customAction == ACTION_ITEM_ACTION_REQUEST) {
                val action = args.getString(EXTRA_ITEM_ACTION)
                    ?.let { name -> ItemAction.entries.firstOrNull { it.name == name } }
                val itemId = args.getString(EXTRA_ITEM_ACTION_ID)
                if (action == null || itemId == null) {
                    Diag.warn("item-actions", "dewidebug an item action arrived unreadable: action=$action id=$itemId")
                    return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                }
                val request = ItemActionRequest(
                    action,
                    MediaItemId(itemId),
                    args.getLong(EXTRA_ITEM_ACTION_POSITION),
                    "the notification",
                )
                Diag.log(
                    "item-actions",
                    "dewidebug $action for $itemId at ${request.positionMs}ms reached the app; " +
                        "delivered=${_itemActionRequests.tryEmit(request)}",
                )
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (command.customAction != ACTION_SWITCH_LISTENING) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            val from = args.getString(EXTRA_SWITCH_FROM) ?: "the session"
            Diag.log("switch", "switch requested from $from; delivered=${_switchRequests.tryEmit(from)}")
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun setSubtitleLanguage(languageCode: String?) {
        withController { controller ->
            val id = controller.currentMediaItem?.mediaId
            captions.choose(languageCode)
            applySubtitleLanguage(controller)
            _state.value = controller.currentPlaybackState()
            Diag.log(
                "subtitles",
                if (languageCode == null) {
                    "off on $id, and off for every item and every launch until turned on"
                } else {
                    "language -> $languageCode, for this and every next item and launch"
                },
            )
        }
    }

    /**
     * Disabling the whole track type is what actually turns captions off: leaving it enabled with
     * no preferred language lets the player fall back to a default track, so "off" would quietly
     * still show something.
     *
     * Re-applied on every item as well as on every change. Captions are a sitting-level choice,
     * not a per-video one — Dewi, 2026-08-09: *"I want everything to be maintained going to the
     * next video"* — and re-asserting it costs nothing, where relying on the player to carry
     * selection parameters across a `setMediaItem` is relying on something nobody wrote down.
     */
    private fun applySubtitleLanguage(
        controller: MediaController,
        audioOnly: Boolean = controller.currentMediaItem?.requestMetadata?.extras?.getBoolean(EXTRA_AUDIO_ONLY) == true,
        itemId: String? = controller.currentMediaItem?.mediaId,
    ) {
        val language = captions.languageFor()
        val parameters = controller.trackSelectionParameters
        val textOff = language == null || audioOnly
        if (parameters.preferredTextLanguages.firstOrNull() != language ||
            parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT) != textOff
        ) {
            Diag.log(
                "subtitles",
                "$itemId: captions ${if (textOff) "off" else "on in $language"} [chosen=$language audioOnly=$audioOnly]"
            )
        }
        controller.trackSelectionParameters = parameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, textOff)
            .setPreferredTextLanguage(language)
            .setSelectUndeterminedTextLanguage(language == UNDETERMINED_LANGUAGE)
            .build()
    }

    override fun updateSkipSegments(itemId: MediaItemId, segments: List<SkipSegment>) {
        if (requestedContext.id == itemId.value) requestedContext = requestedContext.copy(skipSegments = segments)
        withController {
            val playing = _state.value?.itemId
            if (playing != itemId) {
                Diag.log(
                    "sponsorblock",
                    "${itemId.value}: newer segments arrived after it stopped playing (now ${playing?.value}); ignored",
                )
                return@withController
            }
            itemContext = itemContext.copy(skipSegments = segments)
            Diag.log(
                "sponsorblock",
                "${itemId.value}: segments updated while playing, ${segments.size} to skip: ${segments.inWords()}",
            )
            _state.value = it.currentPlaybackState()
        }
    }

    private fun logTuning(item: MediaItem, tuned: ItemTuning) {
        if (!tuned.keepsChanges) {
            Diag.log(
                "playback",
                "${item.id.value} is ${item.contentKind.name.lowercase()}: " +
                    "1x, skip-silence off; the saved speed and skip-silence wait for the next talk item",
            )
        } else if (!tuned.keepsSkipSilence) {
            Diag.log(
                "playback",
                "${item.id.value} is a book chapter: ${tuned.speed}x as saved, skip-silence off " +
                    "(saved choice ${if (skipSilence) "on" else "off"}, kept for other talk)",
            )
        }
    }

    override fun setSkipSilence(enabled: Boolean) {
        if (tuning.keepsSkipSilence) {
            skipSilence = enabled
            scope.launch { speedStore.saveSkipSilence(enabled) }
        } else {
            Diag.log(
                "playback",
                "skip-silence $enabled for this item only; a song or a book chapter does not change the saved choice",
            )
        }
        applySkipSilence(enabled)
    }

    override fun setSkipSilenceForNow(enabled: Boolean) {
        applySkipSilence(enabled)
        Diag.log("playback", "skip-silence $enabled for now only; the saved choice is left as it was")
    }

    private fun applySkipSilence(enabled: Boolean) {
        tuning = tuning.copy(skipSilence = enabled)
        withController {
            sendSkipSilence(it, enabled, itemContext.id)
            _state.value = it.currentPlaybackState()
        }
    }

    private fun sendSkipSilence(controller: MediaController, enabled: Boolean, itemId: String?) {
        controller.sendCustomCommand(
            SessionCommand(ACTION_SKIP_SILENCE, Bundle.EMPTY),
            bundleOf(EXTRA_SKIP_SILENCE_ENABLED to enabled, EXTRA_SKIP_SILENCE_ITEM to itemId),
        )
    }

    private val mainThread = android.os.Handler(android.os.Looper.getMainLooper())

    private fun withController(command: (MediaController) -> Unit) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            val count = offMainCommands.incrementAndGet()
            if (count == 1 || count % OFF_MAIN_LOG_EVERY == 0) {
                Diag.log(
                    "playback",
                    "dewidebug a controller command was asked on ${Thread.currentThread().name}, not the main " +
                        "thread: moved to the main thread, where MediaController must be used " +
                        "(command number $count since launch)",
                )
            }
            mainThread.post { withController(command) }
            return
        }
        controller?.let(command) ?: pendingCommands.add(command)
    }

    private val offMainCommands = java.util.concurrent.atomic.AtomicInteger()

    private fun startPositionTicker(controller: MediaController) {
        scope.launch {
            while (isActive) {
                playingNow.await { controller.isPlaying }
                if (controller.isPlaying) {
                    endWatch.tick(
                        SystemClock.elapsedRealtime(),
                        controller.currentPosition,
                        controller.duration.takeIf { it > 0 },
                    )
                    applySkipSegments(controller)
                    _state.value = controller.currentPlaybackState()
                    if (++ticksSinceSave >= TICKS_PER_SAVE) {
                        ticksSinceSave = 0
                        saveProgress(controller)
                    }
                    if (++ticksSinceMemory >= TICKS_PER_MEMORY_LOG) {
                        ticksSinceMemory = 0
                        logMemory()
                    }
                }
                delay(POSITION_TICK_MS)
            }
        }
    }

    /**
     * One line of heap, once a minute while something is playing.
     *
     * Because 0.1.346 died of OutOfMemoryError and the report could not say what had been
     * climbing towards it: a Java OOM stack names whoever allocated last (a 16-byte allocation
     * in Media3's frame-release code), never the hog. A sampled trail can show the shape, and
     * sampling is the only way to see it — a watcher that only reports on change never fires
     * while the number creeps.
     *
     * Sampled on the clock rather than per tick, and only while playing, so it costs one line a
     * minute in a bounded report buffer.
     */
    private fun logMemory() {
        val runtime = Runtime.getRuntime()
        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / BYTES_PER_MB
        val maxMb = runtime.maxMemory() / BYTES_PER_MB
        val nativeMb = Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB
        Vitals.set("memory.heapUsedMb", usedMb.toString())
        Vitals.set("memory.heapMaxMb", maxMb.toString())
        Diag.log(
            "memory",
            "heap ${usedMb}MB of ${maxMb}MB, native ${nativeMb}MB " +
                "(buffered ${_state.value?.bufferedPositionMs?.minus(_state.value?.positionMs ?: 0)}ms ahead)",
        )
    }

    /**
     * Persists the current item's position so it resumes there next time.
     *
     * [chosen] for a seek: the store's small-position floor must not swallow a rewind, and a
     * seek is also worth a line of its own, because "did the rewind reach the store?" was the
     * question report 0.1.496 could not answer.
     *
     * The position is read here, synchronously, and the launches are FIFO on the main dispatcher;
     * the store serialises the writes themselves, because it is a read-modify-write and there are
     * callers outside this class.
     */
    private fun saveProgress(controller: MediaController, chosen: Chosen = Chosen.NO) {
        val own = controller.currentMediaItem?.mediaId?.ifBlank { null }
        val id = own ?: namedId(controller)
        if (id == null) {
            if (controller.currentMediaItem != null && !unsavedLogged) {
                Diag.warn(
                    "playback",
                    "not saving the place: the player has an item but nothing names it (${playerFacts(controller)})",
                )
                unsavedLogged = true
            }
            return
        }
        unsavedLogged = false
        val position = controller.currentPosition.coerceAtLeast(0)
        val duration = controller.duration.takeIf { it > 0 }
        if (resetSeekGuard.leavesOut(id, position, sought = chosen == Chosen.BY_SEEKING)) {
            Diag.log("playback", "dewidebug not saving $id at ${position}ms [$chosen]: it was just marked unplayed")
            return
        }
        val standIn = own == null
        if (chosen != Chosen.NO || (standIn && savedUnderStandIn != id)) {
            val how = if (standIn) "under the id Totum sent, because the receiver names nothing" else "$chosen"
            Diag.log("playback", "saving $id at ${position}ms of ${duration ?: "unknown"}ms — $how")
        }
        savedUnderStandIn = id.takeIf { standIn }
        lastSave = id to scope.launch { progressStore.save(MediaItemId(id), position, duration, chosen) }
    }

    private fun saveOutgoingPlace(controller: MediaController, incomingId: String) {
        val outgoing = controller.currentMediaItem?.mediaId?.ifBlank { null }
        val position = controller.currentPosition.coerceAtLeast(0)
        val duration = controller.duration.takeIf { it > 0 }
        val ended = controller.playbackState == Player.STATE_ENDED
        if (outgoing != null && resetSeekGuard.leavesOut(outgoing, position, sought = false)) {
            Diag.log(
                "playback",
                "dewidebug not saving the place of $outgoing at ${position}ms as $incomingId replaces it: " +
                    "it was just marked unplayed",
            )
            return
        }
        when (val verdict = OutgoingPlace.verdict(outgoing, incomingId, ended, position)) {
            is OutgoingPlace.Verdict.Save -> {
                Diag.log(
                    "playback",
                    "dewidebug saving the place of $outgoing at ${position}ms of ${duration ?: "unknown"}ms " +
                        "[chosen=${verdict.chosen}]: $incomingId is replacing it before its periodic save",
                )
                val id = MediaItemId(outgoing.orEmpty())
                scope.launch { progressStore.save(id, position, duration, verdict.chosen) }
            }
            is OutgoingPlace.Verdict.Keep -> Diag.log(
                "playback",
                "dewidebug not saving the place of ${outgoing ?: "no item"} as $incomingId replaces it: ${verdict.why}",
            )
        }
    }

    private val resetSeekGuard = ResetSeekGuard(SystemClock::elapsedRealtime)
    private var lastSave: Pair<String, Job>? = null
    private var unsavedLogged = false
    private var savedUnderStandIn: String? = null
    private var itemStartedAtMs: Long? = null
    private val endsCounted = EndsCounted(SystemClock::elapsedRealtime)

    private fun sinceItemStartedMs(): Long? = itemStartedAtMs?.let { SystemClock.elapsedRealtime() - it }

    private fun standInFor(player: Player): String? = named.standInFor(player)

    private fun namedId(controller: Player): String? = named.idOf(controller)

    private fun playerFacts(controller: MediaController): String =
        "state=${controller.playbackState} playWhenReady=${controller.playWhenReady} " +
            "playing=${controller.isPlaying} loading=${controller.isLoading} items=${controller.mediaItemCount} " +
            "position=${controller.currentPosition}ms duration=${controller.duration}ms " +
            "remote=${controller.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE} " +
            "source=${controller.currentMediaItem?.localConfiguration?.uri?.scheme} " +
            "error=${controller.playerError?.errorCodeName}"

    @OptIn(markerClass = [UnstableApi::class])
    private fun announceCouldNotPlay(connected: MediaController, error: PlaybackException) {
        val id = connected.currentMediaItem?.mediaId?.ifBlank { null }
        if (id == null) {
            Diag.warn("playback", "${error.errorCodeName} with no recovery, and nothing names the item: user not told")
            return
        }
        val problem = error.problem()
        val hasSound = connected.currentTracks.hasSoundForThisDevice()
        val format = error.erroredFormat()
        Diag.warn(
            "playback",
            "telling the user $id could not play: $problem [format=${format?.mimeType}/${format?.codecs} " +
                "hasSound=$hasSound at=${connected.currentPosition}ms]",
        )
        _events.tryEmit(PlaybackEvent.CouldNotPlay(MediaItemId(id), connected.currentPosition, problem, hasSound))
    }

    private fun announceEnd(how: String, ended: PlaybackEvent.Ended) {
        val id = ended.itemId.value
        endsCounted.alreadyCounted(id, how)?.let { why ->
            Diag.log("playback", "end of $id ($how) not counted again: $why")
            return
        }
        Diag.log(
            "playback",
            "end of $id counted ($how) at ${ended.atMs}ms of ${ended.durationMs ?: "unknown"}ms: " +
                "marked played, the queue may move on",
        )
        scope.launch { progressStore.setPlayed(ended.itemId, played = true) }
        _events.tryEmit(ended)
    }

    private fun becameCurrent(item: ItemContext) {
        resetSeekGuard.clear()
        itemContext = item
        endWatch.start(item.id, item.listedDurationMs)
        startLatency.played(item.id)
        skipsThisItem = 0
        segmentSkips.reset()
        ticksSinceSave = 0
        itemStartedAtMs = SystemClock.elapsedRealtime()
        // Said per video, so a report can tell "SponsorBlock had nothing for this one" from
        // "SponsorBlock never ran" — previously indistinguishable, both silent.
        if (item.kind == MediaKind.VIDEO) {
            Diag.log(
                "sponsorblock",
                "${item.id}: ${item.skipSegments.size} segment(s) to skip: ${item.skipSegments.inWords()}",
            )
        }
        val show = item.showKey?.let { sourceSkips.value[it] }
        Diag.log("playback", "${item.id}: show ${item.showKey?.value ?: "unknown"}, intro/outro ${show ?: "not set"}")
    }

    /** The one place segment-skipping happens, for every pillar. */
    /** Skips this item so far — a few per video at most, so each is worth its own line. */
    private var skipsThisItem = 0

    private val segmentSkips = SegmentSkipDecider()

    private fun applySkipSegments(controller: MediaController) {
        val from = controller.currentPosition.milliseconds
        val duration = controller.duration.takeIf { it > 0 }
        val own = itemContext.showKey?.let { sourceSkips.value[it] }?.segmentsFor(duration).orEmpty()
        val skip = segmentSkips.decide(
            itemContext.skipSegments + own,
            from,
            duration,
            SystemClock.elapsedRealtime(),
        )
        when (skip) {
            SegmentSkip.None -> return
            is SegmentSkip.GivenUp -> {
                Diag.warn(
                    "sponsorblock",
                    "${itemContext.id}: the same skip to ${skip.toMs}ms came up ${skip.repeats} times within " +
                        "${skip.withinMs}ms, at ${from.inWholeMilliseconds}ms of ${duration ?: "unknown"}ms " +
                        "[skips so far=$skipsThisItem]; giving up on skipping this item",
                )
            }
            is SegmentSkip.Seek -> seekPastSegment(controller, skip, from, duration, own)
        }
    }

    private fun seekPastSegment(
        controller: MediaController,
        skip: SegmentSkip.Seek,
        from: kotlin.time.Duration,
        duration: Long?,
        own: List<SkipSegment>,
    ) {
        skipsThisItem++
        endWatch.segmentSkipped(from.inWholeMilliseconds, duration)
        val whose = if (own.skipTargetFor(from) != null) {
            "the intro/outro set for ${itemContext.showKey?.value}"
        } else {
            "SponsorBlock"
        }
        val clamped = skip.clampedFromMs?.let { "; the segment ended at ${it}ms, past the item's ${duration}ms" }
        Diag.log(
            "sponsorblock",
            "skipped ${from.inWholeMilliseconds}ms -> ${skip.toMs}ms " +
                "(skip $skipsThisItem of this item, $whose)" +
                (if (skip.endsItem) ", which ends the item" else "") + clamped.orEmpty(),
        )
        controller.seekTo(skip.toMs)
    }

    private fun noteItemEnd(
        controller: MediaController,
        reason: ItemEndWatch.Reason,
        positionMs: Long = controller.currentPosition,
        durationMs: Long? = controller.duration.takeIf { it > 0 },
    ) {
        val facts = ItemEndWatch.EndFacts(
            wallMs = SystemClock.elapsedRealtime(),
            positionMs = positionMs.coerceAtLeast(0),
            durationMs = durationMs,
            speed = controller.playbackParameters.speed,
            skipSilence = tuning.skipSilence,
            silenceMode = silenceMode.value.name,
        )
        val line = endWatch.end(reason, facts) ?: return
        Diag.log("playback", line)
        Vitals.set("playback.lastEnds", endWatch.lastEnds.joinToString(" || "))
    }

    /**
     * What the session carries about the current item — and therefore what the UI, the notification
     * and the lock screen can each say about it.
     *
     * The session is deliberately the only channel: anything read back in [currentPlaybackState]
     * comes from here, so a UI cannot describe one item while another is playing.
     */
    private fun metadataFor(item: MediaItem, kind: MediaKind): MediaMetadata = shield.face(item).let { face ->
        metadataOf(item, face, kind)
    }

    private fun metadataOf(item: MediaItem, face: ItemFace, kind: MediaKind): MediaMetadata = MediaMetadata.Builder()
        .setTitle(face.title)
        .setArtist(listOfNotNull(item.playedAs, item.author).joinToString(" · ").ifEmpty { null })
        // The show's publisher. Not shown in the system notification, which reads title + artist,
        // so this adds a fact to the app's own player without changing what the lock screen says.
        .setAlbumArtist(item.publisher)
        .setDescription(item.description.takeUnless { face.shielded })
        .setExtras(
            android.os.Bundle().apply {
                putString(EXTRA_REAL_TITLE, item.title)
                putBoolean(EXTRA_SHIELDED, face.shielded)
            },
        )
        .setArtworkUri((face.artworkUrl)?.value?.let(android.net.Uri::parse))
        // Round-trips the pillar through the session so the UI can label it.
        .setMediaType(
            when (kind) {
                MediaKind.VIDEO -> MediaMetadata.MEDIA_TYPE_VIDEO
                MediaKind.PODCAST -> MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE
            },
        )
        .build()

    private fun MediaController.currentPlaybackState(): PlaybackState? {
        val remote = deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
        val current = currentMediaItem?.takeIf { it.mediaId.isNotBlank() }
        if (current != null) {
            castLoad.seen(current.mediaId, current, currentPosition.takeIf { !remote })
            noteBlankTitle(current)
            return gone.waits.seen(itemState(current))
        }
        if (!remote || castDeviceName == null) return null
        return unnamedOnTheTv() ?: loadingOnTheTv()
    }

    private fun MediaController.unnamedOnTheTv(): PlaybackState? {
        if (currentMediaItem == null || playbackState != Player.STATE_READY) return null
        return castLoad.unnamed()?.let { itemState(it).copy(onCastDevice = true) }
    }

    private fun MediaController.loadingOnTheTv(): PlaybackState? {
        val (asked, startMs) = castLoad.loading() ?: return null
        refreshAfterTheHold()
        return itemState(asked).copy(
            isPlaying = false,
            isBuffering = true,
            positionMs = startMs,
            bufferedPositionMs = startMs,
            onCastDevice = true,
            castLoading = true,
        )
    }

    private fun askTheReceiver(controller: MediaController, id: String, item: Media3MediaItem, startMs: Long) {
        if (controller.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) castLoad.asked(id, item, startMs)
    }

    private fun refreshAfterTheHold() {
        holdTimer.removeCallbacksAndMessages(null)
        holdTimer.postDelayed({ controller?.let { _state.value = it.currentPlaybackState() } }, CastLoadHold.HOLD_MS)
    }

    private fun MediaController.castVolumeOf(): CastVolume? {
        if (_nearbyDeviceName.value != null) {
            return nearbyVolumePercent?.let { CastVolume.of(it, MAX_NEARBY_VOLUME, muted = false) }
        }
        return receiverVolume()
    }

    private var blankTitleLoggedFor: String? = null

    private fun CharSequence?.quoted(): String = this?.let { "\"$it\"" } ?: "none"

    private fun noteBlankTitle(current: Media3MediaItem) {
        val blank = current.mediaMetadata.title.isNullOrBlank()
        if (!blank) {
            if (blankTitleLoggedFor == current.mediaId) blankTitleLoggedFor = null
            return
        }
        if (blankTitleLoggedFor == current.mediaId) return
        blankTitleLoggedFor = current.mediaId
        Diag.warn(
            "playback",
            "dewidebug the session's item ${current.mediaId} has a blank title " +
                "[artwork=${current.mediaMetadata.artworkUri ?: "none"} " +
                "artist=${current.mediaMetadata.artist ?: "none"}]; " +
                "the app shows the queue row's instead",
        )
    }

    private fun MediaController.itemState(current: Media3MediaItem): PlaybackState =
        PlaybackState(
            itemId = MediaItemId(current.mediaId),
            title = current.mediaMetadata.title?.toString().orEmpty(),
            realTitle = current.mediaMetadata.extras?.getString(EXTRA_REAL_TITLE),
            shielded = current.mediaMetadata.extras?.getBoolean(EXTRA_SHIELDED) == true,
            artist = current.mediaMetadata.artist?.toString(),
            publisher = current.mediaMetadata.albumArtist?.toString(),
            artworkUrl = current.mediaMetadata.artworkUri?.toString(),
            viewsText = itemContext.viewsText,
            publishedText = itemContext.publishedText,
            publishedAt = itemContext.publishedAt,
            description = current.mediaMetadata.description?.toString(),
            kind = if (current.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE) {
                MediaKind.PODCAST
            } else {
                MediaKind.VIDEO
            },
            isPlaying = isPlaying,
            positionMs = placeNow(),
            durationMs = duration.takeIf { it > 0 },
            // The rate the USER chose, not the player's current one: skip-silence used to race through
            // dead air at up to 8x, and reporting that made the speed button flick to "4x" during
            // every pause in speech — the app appearing to change a setting nobody touched.
            speed = userSpeed,
            hasVideo = HiddenPictureGate.hasVideo(currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO), picturePark),
            hasPictureTrack = currentTracks.containsType(C.TRACK_TYPE_VIDEO),
            picturePark = picturePark,
            undecodableSound = (SoundChoice.of(currentTracks.soundTracksSeen()) as? SoundChoice.Silent)
                ?.undecodable?.takeUnless { isOnAReceiver() },
            videoAspectRatio = videoSize.takeIf { it.width > 0 && it.height > 0 }
                ?.let { it.width * it.pixelWidthHeightRatio / it.height },
            hasEnded = playbackState == Player.STATE_ENDED,
            onCastDevice = deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE ||
                _nearbyDeviceName.value != null,
            castDeviceName = castDeviceName ?: _nearbyDeviceName.value,
            castVideoRefused = castRefused[current.mediaId],
            castVideoHeight = castSentHeights[current.mediaId],
            castVolume = castVolumeOf(),
            sending = sendings.about(current.mediaId),
            live = LocalManifests.isLive(current.localConfiguration?.uri?.toString()),
            isBuffering = playbackState == Player.STATE_BUFFERING,
            wantsToPlay = playWhenReady,
            bufferedPositionMs = bufferedPosition.coerceAtLeast(currentPosition).coerceAtLeast(0),
            skipSegments = itemContext.skipSegments,
            subtitles = itemContext.subtitles,
            subtitleChoices = subtitleChoices(itemContext.subtitles, currentTracks.textTracksSeen()),
            subtitleLanguage = captions.languageFor(),
            skipSilence = tuning.skipSilence,
            volumeBoost = volumeBoost,
            chapters = itemContext.chapters,
            showKey = itemContext.showKey,
            contentKind = itemContext.contentKind,
            playReason = playReason?.takeIf { it.first == current.mediaId }?.second,
            reasonsGiven = reasonsGiven.get(),
        )

    /**
     * What we are TELLING Media3 each caption track is, beside what the URL asks YouTube for.
     *
     * The mime type here is the app's claim; the bytes are YouTube's answer to the URL's `fmt`.
     * When they disagree the parser fails with `contentIsMalformed=true` and the only trace is a
     * Media3 load error naming neither — which is what six consecutive failures in CI on
     * 2026-09-20 looked like, all during SABR playback while the ordinary-route subtitle test
     * passed. A count of tracks could not answer "which one, asking for what, declared as what",
     * so it is said per track, once per play.
     */
    private fun describeSubtitles(item: MediaItem, subtitles: List<SubtitleTrack>) {
        if (subtitles.isEmpty()) {
            Diag.log("subtitles", "${item.id.value}: none offered")
            return
        }
        val described = subtitles.joinToString(" | ") { track ->
            val fmt = runCatching { track.url.value.toUri().getQueryParameter("fmt") }.getOrNull() ?: "no fmt"
            val from = if (track.isSavedOnThisDevice) "from the copy saved on this phone" else "asks=$fmt"
            "${track.languageCode}/${track.label} declared=${track.format.mimeType} $from"
        }
        Diag.log("subtitles", "${item.id.value}: ${subtitles.size} track(s) — $described")
    }

    private companion object {
        const val POSITION_TICK_MS = 500L
        const val SHARE_FILE_WAIT_MS = 10_000L

        /** A minute at [POSITION_TICK_MS], so the heap trail is one line a minute while playing. */
        const val TICKS_PER_MEMORY_LOG = 120
        const val BYTES_PER_MB = 1024L * 1024L
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 3.0f

        /** Persist progress every ~5s of playback (10 ticks of 500ms). */
        const val TICKS_PER_SAVE = 10

        /** Room for a burst of ends without ever suspending the player's callback thread. */
        const val EVENT_BUFFER = 8
        const val OFF_MAIN_LOG_EVERY = 50
        const val MAX_NEARBY_VOLUME = 100
    }
}

/**
 * Whether a failure is the kind a freshly-resolved URL might fix, and which kind it is — null
 * when the status says nothing about the address.
 *
 * Matched on the cause chain rather than the top-level error code, because the code is not
 * reliable: the real report carried ERROR_CODE_IO_UNSPECIFIED even though the cause was a
 * plain 403.
 *
 * The URL is carried out of the exception because a 403 alone cannot say whether the lease ran
 * out or the stream is being refused, and those need opposite amounts of patience. See
 * [leaseVerdict], which holds the judgement in a form a JVM test can reach.
 */
@UnstableApi
internal fun PlaybackException.deadAddressReason(nowEpochSeconds: Long): StreamFailure.Reason? {
    var cause: Throwable? = this
    while (cause != null) {
        val http = cause as? HttpDataSource.InvalidResponseCodeException
        if (http != null && isExpiredStatus(http.responseCode)) {
            val url = http.dataSpec.uri.toString()
            val verdict = leaseVerdict(url, nowEpochSeconds)
            // The INPUTS, not only the verdict. "Expired" appeared 14 times in one report and there
            // was no way to tell from it that every one of those URLs had six hours left to run.
            //
            // The CLIENT is here because it is the open question a refusal raises and nothing could
            // answer it: 0.1.390's refused URLs were all `c=ANDROID_VR`, which is one of yt-dlp's
            // own defaults, and every refusal was on a range deep into the item (1689219ms of
            // 2260648ms, then 1800024ms). Whether that pairing is the cause is not something this
            // app can decide from here, so it is counted per client and left for the next report
            // to settle rather than guessed at with a flag.
            val client = streamClient(url)
            val lease = leaseSecondsLeft(url, nowEpochSeconds)?.let { "${it}s of its lease left" }
                ?: "no lease to read"
            Vitals.add("playback.refusedBy.$client")
            Diag.log(
                "playback",
                "HTTP ${http.responseCode} from client $client on a stream with $lease -> $verdict",
            )
            return verdict
        }
        cause = cause.cause
    }
    return null
}

/**
 * What, if anything, could still get this playing again — null when nothing could.
 *
 * The address is judged first because a 403 arrives as an [HttpDataSource] failure too, and a dead
 * or refused address deserves an answer of its own rather than a wait for a network that is
 * already there.
 */
@UnstableApi
internal fun PlaybackException.recoverableReason(
    nowEpochSeconds: Long = System.currentTimeMillis() / MILLIS_PER_SECOND,
    playingLocalFile: Boolean = false,
): StreamFailure.Reason? =
    recoveryReasonFrom(
        deadAddressReason(nowEpochSeconds),
        isSabrPrematureEnd(),
        isUnreachable(),
        unparsable(playingLocalFile)
    )

@UnstableApi
internal fun PlaybackException.unparsable(playingLocalFile: Boolean): Unparsable {
    var cause: Throwable? = this
    while (cause != null) {
        if (cause is UnrecognizedInputFormatException) {
            return if (cause.uri.scheme == "file" || playingLocalFile) Unparsable.LOCAL_FILE else Unparsable.STREAM
        }
        if (cause is ParserException) return if (playingLocalFile) Unparsable.LOCAL_FILE else Unparsable.STREAM
        if (cause is FileDataSource.FileDataSourceException) return Unparsable.LOCAL_FILE
        cause = cause.cause
    }
    return Unparsable.NO
}

/**
 * Which answer wins when more than one applies.
 *
 * Split out from the extension above so the ORDER is unit-testable, for the same reason
 * [isExpiredStatus] and [leaseVerdict] are: building a Media3 [PlaybackException] reads
 * `SystemClock`, which a JVM unit test cannot call at all.
 *
 * **A SABR stall outranks an unreachable network, and that costs something real.** A stalled stream
 * IS an [java.io.IOException], so both tests match whenever SABR gives up during an outage — and it
 * gives up fast: a refused connection or a dead DNS fails in under a millisecond, so the read's whole
 * six-fetch budget is spent before the network has had any time to come back. Landing on `Rejected`
 * means `REFUSED_MAX_ATTEMPTS` of one and no `awaitNetwork`, so walking into a tunnel ends a SABR item
 * on the spot where an ordinary HTTP stream would have waited. Kept this way on purpose for now: an
 * address YouTube is refusing to serve needs a fresh resolve and not a wait, and that is the case this
 * ordering was written for. Changing it would change what recovery does in the wild, so it is pinned
 * by a test rather than left to be rediscovered.
 */
internal enum class Unparsable { NO, LOCAL_FILE, STREAM }

internal fun recoveryReasonFrom(
    address: StreamFailure.Reason?,
    sabrStalled: Boolean,
    unreachable: Boolean,
    unparsable: Unparsable = Unparsable.NO,
): StreamFailure.Reason? = when {
    unparsable == Unparsable.LOCAL_FILE -> StreamFailure.Reason.UnreadableCopy
    unparsable == Unparsable.STREAM -> StreamFailure.Reason.Rejected
    address != null -> address
    sabrStalled -> StreamFailure.Reason.Rejected
    unreachable -> StreamFailure.Reason.Unreachable
    else -> null
}

private const val EXTRA_REAL_TITLE = "totum.realTitle"
private const val EXTRA_SHIELDED = "totum.shielded"
private const val MILLIS_PER_SECOND = 1_000L

/** How long the URL's own lease has left, negative once it is past; null when it carries none. */
internal fun leaseSecondsLeft(url: String, nowEpochSeconds: Long): Long? =
    LEASE.find(url)?.groupValues?.get(1)?.toLongOrNull()?.minus(nowEpochSeconds)

/**
 * Which YouTube client signed this address, from the `c=` it carries — `none` when it carries no
 * such parameter, which is every URL that is not googlevideo's.
 *
 * Worth naming because a refusal is a fact about the *client*, not about the video: yt-dlp asks
 * several and hands back whichever offered the best format, so two plays of the same item can be
 * signed by different clients and behave differently. Nothing in a report could previously say
 * which, and the URL is truncated in the trail well before `c=`.
 */
internal fun streamClient(url: String): String =
    CLIENT.find(url)?.groupValues?.get(1) ?: "none"

private val CLIENT = Regex("""[?&]c=([A-Za-z0-9_]+)""")

/**
 * Whether a 403/410 means the lease ran out or the stream is being refused.
 *
 * Every googlevideo address carries the epoch second it dies at, in `expire`, so this is readable
 * rather than guessable — and it was being read backwards. Report 0.1.390: a 403 at 18:31Z on a
 * URL stamped `expire=1787013060`, which is 00:31Z the following morning. Nearly six hours of
 * lease left, called an expiry, and three re-resolves spent on it at 12–18 seconds each.
 *
 * Split out from the cause-chain walk above for the same reason [isExpiredStatus] is: building a
 * Media3 exception needs an `android.net.Uri`, which a JVM test cannot make, and this is the part
 * with the judgement in it. [StreamFailure.Reason.Expired] is the fallback throughout — a URL with
 * no lease to read (a podcast enclosure, the home torrent server) keeps the behaviour it has always
 * had, and one wasted retry is the cheaper of the two mistakes.
 */
internal fun leaseVerdict(url: String, nowEpochSeconds: Long): StreamFailure.Reason {
    val left = leaseSecondsLeft(url, nowEpochSeconds) ?: return StreamFailure.Reason.Expired
    return if (left <= 0) StreamFailure.Reason.Expired else StreamFailure.Reason.Rejected
}

/** Anchored on the parameter boundary, so `expires_in` is not mistaken for the lease. */
private val LEASE = Regex("""[?&]expire=(\d+)""")

/**
 * Whether the failure was the connection itself rather than the content.
 *
 * Matched on the cause chain for the same reason [looksExpired] is: the top-level code lies.
 * An [IOException] under a playback error means the bytes did not arrive — no route, DNS,
 * reset, timeout — and every one of those is fixed by the network coming back, so they get
 * one shared answer rather than a list of exception types that would inevitably miss one.
 * An [HttpDataSource.InvalidResponseCodeException] is excluded: the server answered, so this
 * is the content's problem, not the connection's.
 */
@UnstableApi
internal fun PlaybackException.isUnreachable(): Boolean {
    var cause: Throwable? = this
    while (cause != null) {
        if (cause is HttpDataSource.InvalidResponseCodeException) return false
        // A stalled SABR stream is NOT a dead network, and treating it as one makes recovery wait for a
        // connection that is already there. Checked before the IOException catch-all because it IS one.
        if (cause is SabrPrematureEndException || cause.isLocalOrParse()) return false
        if (cause is IOException) return true
        cause = cause.cause
    }
    return false
}

@UnstableApi
private fun Throwable.isLocalOrParse(): Boolean =
    this is ParserException || this is FileDataSource.FileDataSourceException

/** Whether a SABR stream stopped short — a refusal to serve, not a network fault. */
internal fun PlaybackException.isSabrPrematureEnd(): Boolean {
    var cause: Throwable? = this
    while (cause != null) {
        if (cause is SabrPrematureEndException) return true
        cause = cause.cause
    }
    return false
}

/**
 * A stream URL short enough to log and safe to keep.
 *
 * Host and path answer the questions that matter — which CDN, and whether this is a
 * progressive stream, an HLS manifest or a local file — while the query carries only a
 * signature and an expiry, which are secret, enormous, and never the reason something broke.
 */
internal fun String.forLog(): String = substringBefore('?').let {
    if (length > it.length) "$it?…" else it
}
