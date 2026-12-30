package com.dewijones92.totum.playback.fake

import androidx.media3.common.Player
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.domain.Listening
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PictureRung
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.playback.CastVolume
import com.dewijones92.totum.playback.ItemActionRequest
import com.dewijones92.totum.playback.JumpsDuringRestarts
import com.dewijones92.totum.playback.NearbyConnection
import com.dewijones92.totum.playback.NearbyMiss
import com.dewijones92.totum.playback.PlaybackContext
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackEvent
import com.dewijones92.totum.playback.PlaybackProblem
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.PlayerLoudness
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.playback.ScreenTargets
import com.dewijones92.totum.playback.SeekSteps
import com.dewijones92.totum.playback.SkipDirection
import com.dewijones92.totum.playback.StreamFailure
import com.dewijones92.totum.playback.VideoRung
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.WentAway
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.control.SoundSent
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.CopyOnWriteArrayList

/** In-memory [PlaybackController] for tests and Compose previews. */
// The count is PlaybackController's own surface plus a few test hooks; the real
// implementation carries the same suppression for the same reason.
@Suppress("TooManyFunctions")
public class FakePlaybackController(override val player: Player? = null) : PlaybackController {

    private val switches = MutableSharedFlow<String>(extraBufferCapacity = 8)
    override val switchRequests: Flow<String> = switches
    public val skips: MutableSharedFlow<SkipDirection> = MutableSharedFlow(extraBufferCapacity = 8)
    override val skipRequests: Flow<SkipDirection> = skips
    public val itemActions: MutableSharedFlow<ItemActionRequest> = MutableSharedFlow(extraBufferCapacity = 8)
    override val itemActionRequests: Flow<ItemActionRequest> = itemActions

    public var switchButton: Listening? = null
        private set

    override fun showSwitchButton(to: Listening?) {
        switchButton = to
    }

    public var playbackContext: PlaybackContext = PlaybackContext()
        private set

    override fun setPlaybackContext(context: PlaybackContext) {
        playbackContext = context
    }

    public val playReasons: MutableList<Pair<MediaItemId, PlayReason>> = CopyOnWriteArrayList()

    override fun setPlayReason(itemId: MediaItemId, reason: PlayReason) {
        playReasons += itemId to reason
        _state.update {
            if (it?.itemId == itemId) it.copy(playReason = reason, reasonsGiven = playReasons.size) else it
        }
    }

    public fun tapSwitchInNotification() {
        switches.tryEmit("notification")
    }

    /** Every play() in order — lets a test assert how MANY times something was played. */
    public val played: MutableList<String> = CopyOnWriteArrayList()

    private val _state = MutableStateFlow<PlaybackState?>(null)
    override val state: StateFlow<PlaybackState?> = _state
    public val castDeviceFlow: MutableStateFlow<String?> = MutableStateFlow(null)
    override val castDevice: StateFlow<String?> = castDeviceFlow

    public val playsOnFlow: MutableStateFlow<PlaysOn?> = MutableStateFlow(null)
    override val playsOn: StateFlow<PlaysOn?> = playsOnFlow

    public val screensFlow: MutableStateFlow<ScreenTargets> = MutableStateFlow(ScreenTargets())
    override val screens: StateFlow<ScreenTargets> = screensFlow
    public val screenRequests: MutableList<String?> = CopyOnWriteArrayList()

    override fun playOnScreen(screenId: String?) {
        screenRequests += screenId
    }

    public val shownOnScreens: MutableList<Triple<String, String, String>> = CopyOnWriteArrayList()

    override fun showPictureOnScreen(screenId: String, picturePath: String, title: String) {
        shownOnScreens += Triple(screenId, picturePath, title)
    }

    public val clearedScreens: MutableList<String> = CopyOnWriteArrayList()

    override fun clearScreen(screenId: String) {
        clearedScreens += screenId
    }

    public val nearbyDeviceFlow: MutableStateFlow<String?> = MutableStateFlow(null)
    override val nearbyDeviceName: StateFlow<String?> = nearbyDeviceFlow

    public val nearbyConnectionFlow: MutableStateFlow<NearbyConnection?> = MutableStateFlow(null)
    override val nearbyConnection: StateFlow<NearbyConnection?> = nearbyConnectionFlow

    public var nearbyAnswersAtOnce: Boolean = true

    public fun nearbyAnswers(device: DiscoveredDevice) {
        nearbyConnectionFlow.value = NearbyConnection(device.id, nearbyConnects.size)
        nearbyDeviceFlow.value = device.name
        castDeviceFlow.value = device.name
        playsOnFlow.value = PlaysOn(device.name, showsPictures = true)
    }

    public val nearbyMissFlow: MutableStateFlow<NearbyMiss?> = MutableStateFlow(null)
    override val nearbyMiss: StateFlow<NearbyMiss?> = nearbyMissFlow

    public fun nearbyFails(device: DiscoveredDevice, problem: String) {
        nearbyProblemFlow.value = problem
        nearbyMissFlow.value = NearbyMiss(device.id, nearbyConnects.size)
    }

    public val wentAwayFlow: MutableStateFlow<WentAway?> = MutableStateFlow(null)
    override val wentAway: StateFlow<WentAway?> = wentAwayFlow

    public val nearbyProblemFlow: MutableStateFlow<String?> = MutableStateFlow(null)
    override val nearbyProblem: StateFlow<String?> = nearbyProblemFlow

    public val nearbyConnects: MutableList<Triple<DiscoveredDevice, HapCredentials?, Boolean>> = CopyOnWriteArrayList()
    public var nearbyDisconnects: Int = 0
    public val nearbyAbandons: MutableList<String> = CopyOnWriteArrayList()
    public val nearbyVolumes: MutableList<Int> = CopyOnWriteArrayList()
    public val nearbySounds: MutableList<SoundSent> = CopyOnWriteArrayList()

    override fun connectNearby(device: DiscoveredDevice, credentials: HapCredentials?, requestItemIfIdle: Boolean) {
        nearbyConnects += Triple(device, credentials, requestItemIfIdle)
        nearbyProblemFlow.value = null
        if (nearbyAnswersAtOnce) nearbyAnswers(device)
    }

    override fun disconnectNearby() {
        nearbyDisconnects++
        nearbyConnectionFlow.value = null
        nearbyDeviceFlow.value = null
        castDeviceFlow.value = null
        playsOnFlow.value = null
    }

    override fun abandonNearbyConnect(why: String) {
        nearbyAbandons += why
    }

    override fun setNearbyVolume(percent: Int) {
        nearbyVolumes += percent
    }

    override fun chooseNearbySound(choice: SoundSent) {
        nearbySounds += choice
    }

    private val _streamFailures = MutableSharedFlow<StreamFailure>(extraBufferCapacity = 1)
    override val streamFailures: Flow<StreamFailure> = _streamFailures.asSharedFlow()

    private val _events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = EVENT_BUFFER)
    override val events: Flow<PlaybackEvent> = _events.asSharedFlow()

    /** Lets a test drive the expired-stream path without a player or a network. */
    /**
     * Ends whatever is playing, so a test can exercise end-of-item behaviour.
     *
     * Needed because auto-advance is now driven purely by [PlaybackState.hasEnded]: without a
     * way to reach that state there is no way to test the thing at all, and the shorts reel's
     * advance is only reachable through it.
     */
    /**
     * Publishes an arbitrary state, so a test can drive a consumer of [state] directly.
     *
     * Needed for anything that reacts to the state stream rather than to a play() call —
     * the YouTube watch-history sync, for one, which has to be exercised across pillars and
     * with and without a video track.
     */
    public fun emitState(state: PlaybackState?) {
        _state.value = state
    }

    public fun endCurrent() {
        // Loud, because silence here is unreadable. This used to hide behind `?.let`, so ending
        // before anything had started emitted no event and left no trace -- and the only symptom
        // was the advancer's consumer timing out, which reads as "advancing is broken" when in
        // fact nothing had ever ended. See EndingNothingIsATestBugTest.
        val current = checkNotNull(_state.value) {
            "endCurrent() while nothing is playing -- wait for playback to start before ending it"
        }
        // Both, because the real controller does both: the state is how things ARE, the event is
        // what happened. A fake that emitted only one would let a consumer of the other pass.
        _events.tryEmit(PlaybackEvent.Ended(current.itemId, current.positionMs, current.durationMs))
        _state.update { it?.copy(hasEnded = true, isPlaying = false) }
    }

    /**
     * Suspending, so the failure is genuinely delivered before the test looks at the result.
     *
     * It used to `tryEmit`, which put the value in a one-slot buffer that the collector never
     * drained under a test dispatcher: a test could drive four failures, see no complaint, and
     * conclude recovery had ignored them — when nothing had ever reached it. An empty capture is
     * not evidence of an empty world, and a fake that drops the signal under test is the worst
     * place to learn that.
     */
    public suspend fun failStream(failure: StreamFailure) {
        // A failed stream is a STOPPED player, which the real controller reaches by going idle.
        // Leaving isPlaying true here let a "has it recovered on its own?" check answer yes for a
        // stream that had just died — the fake asserting the opposite of what it was modelling.
        _state.update { it?.copy(isPlaying = false, isBuffering = false) }
        _streamFailures.emit(failure)
    }

    public fun failToPlay(problem: PlaybackProblem, hasSound: Boolean = true) {
        val current = checkNotNull(_state.value) {
            "failToPlay() while nothing is playing -- wait for playback to start before failing it"
        }
        _state.update { it?.copy(isPlaying = false, isBuffering = false) }
        _events.tryEmit(PlaybackEvent.CouldNotPlay(current.itemId, current.positionMs, problem, hasSound))
    }

    /** Its sound goes on, if it has one: unlike [failToPlay], the player itself does not stop. */
    public fun leaveThePictureOut(problem: PlaybackProblem.CannotDecode, hasSound: Boolean = true) {
        val current = checkNotNull(_state.value) { "leaveThePictureOut() while nothing is playing" }
        val leftOut = PlaybackEvent.PictureLeftOut(current.itemId, current.positionMs, problem, hasSound)
        silence = leftOut.takeUnless { hasSound }
        _events.tryEmit(leftOut)
    }

    /** A sound with no decoder, and no picture: the player runs on to the end without an error. */
    public fun runInSilence(problem: PlaybackProblem.CannotDecode) {
        val current = checkNotNull(_state.value) { "runInSilence() while nothing is playing" }
        val silent = PlaybackEvent.CouldNotPlay(current.itemId, current.positionMs, problem, hasSound = false)
        silence = silent
        _events.tryEmit(silent)
    }

    /** What the player says of an item that nothing is left of, and says again when it is started again with play. */
    private var silence: PlaybackEvent? = null

    /** Whatever plays runs on to its real end, heard or not. False when the player was stopped: then no end comes. */
    public fun runToTheEnd(): Boolean {
        if (_state.value?.isPlaying != true) return false
        endCurrent()
        return true
    }

    public fun refuseThere(
        device: String?,
        reason: String,
        mayMoveOn: Boolean,
        fileIsGone: Boolean = false,
        wantsANewAddress: Boolean = false,
        isPaused: Boolean = false,
    ) {
        val current = checkNotNull(_state.value) { "refuseThere() while nothing is playing" }
        _state.update { it?.copy(isPlaying = false, isBuffering = false, wantsToPlay = false) }
        _events.tryEmit(
            PlaybackEvent.RefusedThere(
                current.itemId,
                current.positionMs,
                device,
                reason,
                mayMoveOn,
                fileIsGone,
                wantsANewAddress,
                isPaused,
            ),
        )
    }

    /** Segments handed to the most recent [play] call, for assertions. */
    public var lastSkipSegments: List<SkipSegment> = emptyList()
        private set

    /** localPath handed to the most recent [play] call, for assertions. */
    public var lastLocalPath: String? = null

    /**
     * The item as played, URL included.
     *
     * The id alone cannot answer "which STREAM did it choose", which is the whole question when
     * Listen mode swaps a torrent's video URL for its audio-only one.
     */
    public var lastItem: MediaItem? = null
        private set

    /** audioUrl handed to the most recent [play] call, for assertions. */
    public var lastAudioUrl: HttpUrl? = null

    /** Where playback was asked to START — how a resume is told apart from a restart. */
    public var lastStartPositionMs: Long = 0
        private set

    /** The jump that the most recent [play] started at, in place of the position it was given. */
    public var lastJump: JumpsDuringRestarts.Jump? = null
        private set

    override val jumps: JumpsDuringRestarts = JumpsDuringRestarts()

    private fun personJumped() {
        _state.value?.let { jumps.jumped(it.itemId, it.positionMs) }
    }

    public var lastAudioOnly: Boolean = false

    public var lastVideoLadder: List<VideoRung> = emptyList()
        private set

    public var lastPinnedPicture: PictureRung? = null
        private set

    public var armedVideoLadder: List<VideoRung> = emptyList()
        private set
    public var armedPinnedPicture: PictureRung? = null
        private set

    public var lastPicture: Picture = Picture.UNKNOWN
        private set

    public var armedPicture: Picture = Picture.UNKNOWN
        private set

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
        silence = null
        lastPicture = picture
        lastVideoLadder = videoLadder
        lastPinnedPicture = pinnedPicture
        played += item.id.value
        if (adoptable?.id == item.id) adopted += item.id.value
        adoptable = null
        armedItem = null
        val startPaused = heldPaused == item.id
        if (startPaused) heldPaused = null
        lastPlayStartedPaused = startPaused
        lastItem = item
        lastSkipSegments = skipSegments
        lastLocalPath = localPath
        lastAudioUrl = audioUrl
        lastJump = jumps.of(item.id)
        lastStartPositionMs = lastJump?.toMs ?: startPositionMs
        lastAudioOnly = audioOnly
        _state.value = PlaybackState(
            itemId = item.id,
            title = item.title,
            artist = item.author,
            publisher = item.publisher,
            artworkUrl = item.thumbnailUrl?.value,
            description = item.description,
            kind = kind,
            isPlaying = !startPaused,
            // A played item is INTENDED to play. Without this the fake modelled "moving but not meant
            // to be", which is a state the real player never reports on a fresh play, and it made the
            // first toggle after play() read as "start" rather than "stop".
            wantsToPlay = !startPaused,
            positionMs = 0,
            durationMs = item.duration?.inWholeMilliseconds,
            speed = 1.0f,
            skipSegments = skipSegments,
            chapters = item.chapters,
            subtitles = subtitles,
            subtitleLanguage = subtitleLanguage,
            playReason = playReasons.lastOrNull { it.first == item.id }?.second,
            reasonsGiven = playReasons.size,
        )
    }

    override fun setSubtitleLanguage(languageCode: String?) {
        subtitleLanguage = languageCode
        _state.value = _state.value?.copy(subtitleLanguage = languageCode)
    }

    private var subtitleLanguage: String? = null

    /**
     * Toggles INTENT, like the real controller — not motion.
     *
     * It flipped `isPlaying`, which is a different thing while BUFFERING: a stalling stream reports
     * `isPlaying = false` with `wantsToPlay = true`, so a fake that flips motion would model a tap as
     * "start playing" when the real player pauses. That is the very bug this models (the real
     * `togglePlayPause` branched on `isPlaying`, so pause was inert on a spinner), and a fake that gets
     * it wrong lets a test pass on either behaviour.
     *
     * `isPlaying` follows intent EXCEPT while buffering, where the player is trying and failing.
     */
    override fun togglePlayPause() {
        _state.update { state ->
            state?.let {
                val wants = !it.wantsToPlay
                it.copy(wantsToPlay = wants, isPlaying = wants && !it.isBuffering)
            }
        }
        if (_state.value?.wantsToPlay == true) silence?.let(_events::tryEmit)
    }

    private var heldPaused: MediaItemId? = null

    public var lastPlayStartedPaused: Boolean = false
        private set

    override fun holdPausedForNextPlay(itemId: MediaItemId?) {
        heldPaused = itemId
    }

    override fun setPlaying(wanted: Boolean) {
        _state.update { it?.copy(wantsToPlay = wanted, isPlaying = wanted && !it.isBuffering) }
    }

    public val resetItems: MutableList<MediaItemId> = CopyOnWriteArrayList()

    override fun seekTo(positionMs: Long) {
        _state.update { it?.copy(positionMs = positionMs.coerceAtLeast(0)) }
        personJumped()
    }

    override fun resetToStart(itemId: MediaItemId) {
        resetItems += itemId
        if (_state.value?.itemId == itemId) jumps.jumped(itemId, 0)
        if (armedNext == itemId) disarmNext("${itemId.value} was marked unplayed")
        _state.update { state ->
            if (state?.itemId != itemId) {
                state
            } else {
                state.copy(
                    positionMs = 0,
                    hasEnded = false,
                    isPlaying = if (state.hasEnded) false else state.isPlaying,
                    wantsToPlay = if (state.hasEnded) false else state.wantsToPlay,
                )
            }
        }
    }

    override fun seekBackward() {
        _state.update { it?.copy(positionMs = (it.positionMs - SeekSteps.BACK_MS).coerceAtLeast(0)) }
        personJumped()
    }

    override fun seekForward() {
        _state.update { it?.copy(positionMs = it.positionMs + SeekSteps.FORWARD_MS) }
        personJumped()
    }

    public val savedSpeeds: MutableList<Float> = CopyOnWriteArrayList()
    public val savedSkipSilence: MutableList<Boolean> = CopyOnWriteArrayList()

    override fun setSpeed(speed: Float) {
        savedSpeeds += speed
        _state.update { it?.copy(speed = speed) }
    }

    override fun setSpeedForNow(speed: Float) {
        _state.update { it?.copy(speed = speed) }
    }

    public val fadeLevels: MutableList<Float> = CopyOnWriteArrayList()

    override fun setFadeLevel(level: Float) {
        fadeLevels += level
        loudness.fadeTo(level)
    }

    public val heardLevels: MutableList<Float> = CopyOnWriteArrayList()
    private val loudness: PlayerLoudness = PlayerLoudness(::hearLoudness)

    private fun hearLoudness() {
        heardLevels += loudness.level
    }

    override fun lowerForASound(): AutoCloseable = loudness.lower()

    public var castVolumeAsked: Float? = null

    override fun setCastVolume(fraction: Float) {
        castVolumeAsked = fraction
        _state.update { current ->
            current?.copy(
                castVolume = current.castVolume?.let { v ->
                    CastVolume.of(CastVolume.levelFor(fraction, v.max), v.max, v.muted)
                },
            )
        }
    }

    /** What was nominated for preloading, so a test can assert data was (or was not) spent. */
    public var preloaded: MutableList<HttpUrl> = CopyOnWriteArrayList()

    /** Which item each nomination was for, which is what the real preloader keys on. */
    public var preloadedFor: MutableList<MediaItemId> = CopyOnWriteArrayList()

    public var preloadedAudio: MutableList<HttpUrl?> = CopyOnWriteArrayList()

    public var armedItem: MediaItem? = null
        private set
    public var armedLocalPath: String? = null
        private set
    public var armedAudioUrl: HttpUrl? = null
        private set
    public var armedAudioOnly: Boolean = false
        private set
    public var armedSkipSegments: List<SkipSegment> = emptyList()
        private set
    public var armedSubtitles: List<SubtitleTrack> = emptyList()
        private set
    public val disarmReasons: MutableList<String> = CopyOnWriteArrayList()
    public val adopted: MutableList<String> = CopyOnWriteArrayList()
    private var adoptable: MediaItem? = null

    override val armedNext: MediaItemId? get() = armedItem?.id

    override fun armNext(
        item: MediaItem,
        kind: MediaKind,
        skipSegments: List<SkipSegment>,
        localPath: String?,
        audioUrl: HttpUrl?,
        subtitles: List<SubtitleTrack>,
        audioOnly: Boolean,
        videoLadder: List<VideoRung>,
        pinnedPicture: PictureRung?,
        picture: Picture,
    ) {
        armedPicture = picture
        armedVideoLadder = videoLadder
        armedPinnedPicture = pinnedPicture
        armedItem = item
        armedLocalPath = localPath
        armedAudioUrl = audioUrl
        armedAudioOnly = audioOnly
        armedSkipSegments = skipSegments
        armedSubtitles = subtitles
    }

    override fun disarmNext(reason: String) {
        if (armedItem == null) return
        armedItem = null
        disarmReasons += reason
    }

    public fun crossOver(finished: Boolean = true) {
        val from = checkNotNull(_state.value) { "crossOver() while nothing is playing" }
        val next = checkNotNull(armedItem) { "crossOver() with nothing armed" }
        armedItem = null
        silence = null
        adoptable = next
        _state.value = from.copy(
            itemId = next.id,
            title = next.title,
            artist = next.author,
            positionMs = 0,
            durationMs = next.duration?.inWholeMilliseconds,
            skipSegments = armedSkipSegments,
            subtitles = armedSubtitles,
            hasEnded = false,
            isPlaying = true,
            wantsToPlay = true,
        )
        _events.tryEmit(PlaybackEvent.CrossedOver(next.id, from.itemId, finished))
    }

    override fun preloadNext(itemId: MediaItemId, url: HttpUrl, audioUrl: HttpUrl?, subtitles: List<SubtitleTrack>) {
        preloaded += url
        preloadedFor += itemId
        preloadedAudio += audioUrl
    }

    override fun setVolumeBoost(boost: VolumeBoost) {
        _state.update { it?.copy(volumeBoost = boost) }
    }

    override fun setSkipSilence(enabled: Boolean) {
        savedSkipSilence += enabled
        _state.update { it?.copy(skipSilence = enabled) }
    }

    override fun setSkipSilenceForNow(enabled: Boolean) {
        _state.update { it?.copy(skipSilence = enabled) }
    }

    override fun updateSkipSegments(itemId: MediaItemId, segments: List<SkipSegment>) {
        if (_state.value?.itemId != itemId) return
        lastSkipSegments = segments
        _state.update { it?.copy(skipSegments = segments) }
    }

    private companion object {
        const val EVENT_BUFFER = 8
    }
}
