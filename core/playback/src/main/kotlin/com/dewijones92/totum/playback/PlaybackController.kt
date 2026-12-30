package com.dewijones92.totum.playback

import androidx.media3.common.Player
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.domain.Chapter
import com.dewijones92.totum.domain.Listening
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PictureRung
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.control.SoundSent
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import java.time.Instant

/**
 * The app's single playback seam. Both pillars play through this: a podcast
 * episode and an extracted video are just [MediaItem]s whose [MediaItem.mediaUrl]
 * points at something playable.
 */
public data class VideoRung(val url: HttpUrl, val height: Int, val codec: String?, val fps: Int? = null)

public data class PictureStall(
    val mediaId: String,
    val idleMs: Long,
    val why: String,
    val decoderSpeed: Float? = null,
)

@Suppress("TooManyFunctions")
public interface PlaybackController {

    /** Null when nothing has been queued this session. */
    public val state: StateFlow<PlaybackState?>

    /** The Cast device a session is connected to, whether or not anything is playing on it. */
    public val castDevice: StateFlow<String?>

    /** The device it plays on instead of this phone, with what the device says of itself. */
    public val playsOn: StateFlow<PlaysOn?> get() = NOWHERE_ELSE

    public val screens: StateFlow<ScreenTargets>

    public fun playOnScreen(screenId: String?)

    public fun showPictureOnScreen(screenId: String, picturePath: String, title: String)

    public fun clearScreen(screenId: String)

    public suspend fun sharePhoneFile(path: String): String? = null

    public val screenWantsAnItem: Flow<Unit> get() = emptyFlow()

    public val pictureStalls: Flow<PictureStall> get() = emptyFlow()

    public fun pictureStallHandled(stepped: Boolean) {}

    public fun refreshScreenPage() {}

    /** Name of the currently connected nearby DLNA or AirPlay device, or null when not connected. */
    public val nearbyDeviceName: StateFlow<String?> get() = NO_NEARBY

    public val nearbyConnection: StateFlow<NearbyConnection?> get() = NO_CONNECTION

    public val nearbyMiss: StateFlow<NearbyMiss?> get() = NO_MISS

    /** Latest user-visible problem connecting to or playing on a nearby DLNA or AirPlay device. */
    public val nearbyProblem: StateFlow<String?> get() = NO_NEARBY

    /** The device that went away by itself last, until something plays on another one (ADR 336). */
    public val wentAway: StateFlow<WentAway?> get() = NOTHING_GONE

    public fun connectNearby(
        device: DiscoveredDevice,
        credentials: HapCredentials? = null,
        requestItemIfIdle: Boolean = true,
    ) {}

    public fun disconnectNearby() {}

    public fun abandonNearbyConnect(why: String) {}

    public fun setNearbyVolume(percent: Int) {}

    /** How the surround sound of a film goes to the nearby device now, and from now on. */
    public fun chooseNearbySound(choice: SoundSent) {}

    /**
     * Emits when the current stream died in a way a freshly-resolved URL would fix.
     *
     * A streaming URL is a lease, not an address: YouTube signs one for a few hours and
     * then refuses it. Pause overnight, press play in the morning, and every request comes
     * back 403 — which the player reports as a plain source error and retries forever
     * against a URL that will never work again. That is a real report (0.1.170, paused at
     * 23:50, resumed 06:07, seventeen identical 403s).
     *
     * Pillar-agnostic on purpose. Podcast enclosures move and expire too, and whoever
     * listens re-runs whatever produced the item in the first place, which is the same
     * path for both.
     */
    public val streamFailures: Flow<StreamFailure>

    /**
     * Things that HAPPENED, delivered once each — see [PlaybackEvent] for why this exists
     * alongside [state] rather than being derived from it by every consumer.
     */
    public val events: Flow<PlaybackEvent>

    /**
     * The underlying player, for binding a video surface (the one place the UI
     * renders video). Null until connected, or for backends with no video
     * output (e.g. the fake). Audio-only items simply produce no video frames.
     */
    public val player: Player?

    /**
     * Starts (or restarts) playback of [item]. Plays [localPath] when given
     * (offline download), else streams [MediaItem.mediaUrl]. When [audioUrl] is
     * given, [MediaItem.mediaUrl] is a video-only stream and [audioUrl] its
     * separate audio track — the two are merged for playback (how higher-than-
     * muxed video qualities stream). Any [skipSegments] (e.g. SponsorBlock) are
     * jumped over automatically. [startPositionMs] resumes rather than starting over —
     * how a re-resolved stream picks up where the dead one stopped.
     */
    public fun play(
        item: MediaItem,
        kind: MediaKind = MediaKind.VIDEO,
        skipSegments: List<SkipSegment> = emptyList(),
        localPath: String? = null,
        audioUrl: HttpUrl? = null,
        subtitles: List<SubtitleTrack> = emptyList(),
        startPositionMs: Long = 0,
        audioOnly: Boolean = false,
        videoLadder: List<VideoRung> = emptyList(),
        pinnedPicture: PictureRung? = null,
        picture: Picture = Picture.UNKNOWN,
    )

    /**
     * Chooses the caption language to show, or turns captions off with null.
     *
     * A language rather than a track index: the player already knows which tracks it has,
     * and an index would go stale the moment the item changes — which is exactly when a
     * "keep subtitles on" preference needs to survive.
     */
    public fun setSubtitleLanguage(languageCode: String?)

    /** Toggles play/pause of the current item; no-op when nothing is queued. */
    public fun togglePlayPause()

    /** Pauses (false) or resumes (true) the current item; no-op when nothing is queued. */
    public fun setPlaying(wanted: Boolean)

    /** The next [play] of [itemId] prepares it paused instead of starting it; null cancels. */
    public fun holdPausedForNextPlay(itemId: MediaItemId?)

    /** What a person jumps to while an item is being started again. */
    public val jumps: JumpsDuringRestarts

    /** Seeks the current item to [positionMs] (clamped to [0, duration]). */
    public fun seekTo(positionMs: Long)

    public fun resetToStart(itemId: MediaItemId) {}

    /** Jumps back by the configured increment (10s). */
    public fun seekBackward()

    /** Jumps forward by the configured increment (30s). */
    public fun seekForward()

    /** Sets playback speed (e.g. 1.0, 1.5, 2.0); clamped to a sensible range. */
    public fun setSpeed(speed: Float)

    public fun setSpeedForNow(speed: Float)

    public fun setCastVolume(fraction: Float)

    public fun setFadeLevel(level: Float)

    public fun lowerForASound(): AutoCloseable

    /** Toggles skipping of near-silent stretches (trims dead air, podcast-style). */
    public fun setSkipSilence(enabled: Boolean)

    public fun setSkipSilenceForNow(enabled: Boolean)

    public fun updateSkipSegments(itemId: MediaItemId, segments: List<SkipSegment>)

    /** Lifts quiet audio; remembered per source. Local playback only (not Cast). */
    public fun setVolumeBoost(boost: VolumeBoost)

    public val switchRequests: Flow<String>

    public val skipRequests: Flow<SkipDirection>

    /** A tap on one of the playback notification's item buttons (Play next, Add, Download, Save moment). */
    public val itemActionRequests: Flow<ItemActionRequest> get() = emptyFlow()

    public fun showSwitchButton(to: Listening?)

    public fun setPlaybackContext(context: PlaybackContext)

    public fun setPlayReason(itemId: MediaItemId, reason: PlayReason)

    /**
     * Asks the service to hold the first seconds of [url], so the next track change is not a wait.
     *
     * A nomination, not a fetch: only the service owns media sources, so the app can say what is
     * coming and never build it. Callers decide WHETHER to spend the data — this seam does not
     * check the network, because the caller already knows more about intent than it can.
     *
     * [itemId] is what identifies the nomination, NOT [url]. A stream URL is re-resolved per play
     * and comes back signed, expiring and often in a different format, so the URL held for an item
     * is routinely not the URL that item ends up playing — and comparing them, which is how this
     * used to decide when to let go, could then never match. It never did: report 0.1.359 holds
     * three `still holding … — what started is …` lines where both URLs are the same video at
     * different itags, so the bytes were held for the rest of the session.
     */
    public fun preloadNext(
        itemId: MediaItemId,
        url: HttpUrl,
        audioUrl: HttpUrl? = null,
        subtitles: List<SubtitleTrack> = emptyList(),
    )

    public val armedNext: MediaItemId?

    public fun armNext(
        item: MediaItem,
        kind: MediaKind = MediaKind.VIDEO,
        skipSegments: List<SkipSegment> = emptyList(),
        localPath: String? = null,
        audioUrl: HttpUrl? = null,
        subtitles: List<SubtitleTrack> = emptyList(),
        audioOnly: Boolean = false,
        pinnedPicture: PictureRung? = null,
        picture: Picture = Picture.UNKNOWN,
    )

    public fun disarmNext(reason: String)
}

/** What the UI needs to render a player for the current item. */
public data class PlaybackState(
    val itemId: MediaItemId,
    val title: String,
    val artist: String?,
    /**
     * The publisher behind the show, when the feed names a different one — the second half of
     * "who made this", carried so the player says it as well as the row that led there.
     *
     * Round-trips through the media session's `albumArtist`, like [title] and [artist] do through
     * theirs, rather than being held in a field beside the controller: a fact the session carries
     * cannot go stale against what is actually playing.
     */
    val publisher: String? = null,
    val artworkUrl: String?,
    /**
     * "1.2M views" as the source rendered it, and when it was published — the same facts every
     * list shows under a title, so the video page can say them too.
     *
     * Dewi, 2026-08-06: *"videoviews, datestuff, datepublished ... this additional detail must
     * appear within video page also"*. They arrive here rather than being looked up because the
     * player is the only thing that knows what is playing, and the session is the only channel
     * between the two — a UI that re-fetched them would be a second source of the same truth.
     */
    val viewsText: String? = null,
    val publishedText: String? = null,
    val publishedAt: Instant? = null,
    /** Which pillar is playing — lets the UI show whether it's a video or a podcast. */
    val kind: MediaKind = MediaKind.VIDEO,
    /** The item's description / show notes, when known. Shown on the full player. */
    val description: String? = null,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long?,
    val speed: Float,
    /**
     * True when the current item has a video track to show (vs a podcast /
     * audio-only track). Known from the track list, so it's set before any
     * frame decodes — the UI must show the surface for decoding to begin.
     */
    val hasVideo: Boolean = false,
    /**
     * width/height of the video once decoding reports it; null until then (or
     * for audio). The UI defaults to 16:9 while this is unknown.
     */
    val videoAspectRatio: Float? = null,
    /**
     * True once the current item has played to its end (the player reached the
     * ended state). Drives "up next" autoplay; clears when the next item starts.
     */
    val hasEnded: Boolean = false,
    /** True while the player is buffering (loading/re-buffering) — drives a spinner. */
    val isBuffering: Boolean = false,
    /**
     * Whether playback is INTENDED — the player's own `playWhenReady`, not whether it is moving.
     *
     * Distinct from [isPlaying], which is false for a genuine stall AND for a pause, and therefore
     * cannot tell them apart. That mattered: [StallWatchdog] gated only on [isBuffering], and pausing
     * does not leave the buffering state (verified in Media3 1.10.1 — pausing calls no `setState`, and
     * the only exit from BUFFERING never consults `playWhenReady`; ExoPlayer's own stuck detector gates
     * itself on `shouldPlayWhenReady` for exactly this reason). So a pause during a starved buffer —
     * headphones out, audio focus lost, a lock-screen tap — looked identical to a stall, and 20 seconds
     * later the watchdog re-prepared and PLAYED, out of the phone's speaker.
     *
     * `PlaybackDiagnostics` already reached past this seam to the raw `Player` for the same
     * discriminator; now there is one answer to "is this paused?".
     */
    val wantsToPlay: Boolean = false,
    /**
     * How far media has been loaded ahead, in ms of playback. Defaults to [positionMs] —
     * i.e. nothing buffered — so a source that cannot report it is never mistaken for one
     * holding data.
     *
     * Here because it is the single number that separates the two reasons a player sits
     * frozen: **starved** (nothing buffered — a network or URL problem) versus **stuck**
     * (seconds of media in hand and still not playing — a decoder or player problem). A
     * report on 2026-07-31 showed a video frozen at 2506062ms for 46 seconds and could not
     * distinguish the two, which is the whole reason the mid-item stall response is still
     * undecided. See `StallWatchdog`.
     */
    val bufferedPositionMs: Long = positionMs,
    val onCastDevice: Boolean = false,
    val castDeviceName: String? = null,
    val castVideoRefused: String? = null,
    val castVideoHeight: Int? = null,
    val castVolume: CastVolume? = null,
    /** What is known about sending this item to the device it plays on: the facts behind the card. */
    val sending: Sending? = null,
    val hasPictureTrack: Boolean = false,
    val picturePark: Boolean = false,
    val castLoading: Boolean = false,
    val undecodableSound: String? = null,
    val live: Boolean = false,
    /** Skip (e.g. SponsorBlock) segments for the current item — drawn on the seek bar. */
    val skipSegments: List<SkipSegment> = emptyList(),
    /** Whether silence-skipping (dead-air trimming) is currently on. */
    val skipSilence: Boolean = false,
    val volumeBoost: VolumeBoost = VolumeBoost.OFF,
    /** Chapters of the current item — marked on the seek bar and listed to tap-jump. */
    val chapters: List<Chapter> = emptyList(),
    /** Caption tracks available for the current item; empty when it has none. */
    val subtitles: List<SubtitleTrack> = emptyList(),
    val subtitleChoices: List<SubtitleChoice> = emptyList(),
    /** Language code of the caption track showing, or null for off. */
    val subtitleLanguage: String? = null,
    val showKey: SourceId? = null,
    val contentKind: MediaContentKind = MediaContentKind.STANDARD,
    val songLufs: Double? = null,
    val playReason: PlayReason? = null,
    val reasonsGiven: Int = 0,
    val realTitle: String? = null,
    val shielded: Boolean = false,
) {
    init {
        require(positionMs >= 0) { "positionMs must not be negative" }
        require(durationMs == null || durationMs > 0) { "durationMs must be positive when known" }
        require(speed > 0) { "speed must be positive" }
        require(videoAspectRatio == null || videoAspectRatio > 0) {
            "videoAspectRatio must be positive when present"
        }
    }

    /** 0.0–1.0 when duration is known, else null. */
    public val progress: Float?
        get() = durationMs?.let { (positionMs.toFloat() / it).coerceIn(0f, 1f) }
}

public data class PlaysOn(
    public val device: String,
    public val showsPictures: Boolean,
    public val way: SendWay = SendWay.UNKNOWN,
)

public data class ScreenTarget(val id: String, val name: String)

public data class ScreenTargets(
    val present: List<ScreenTarget> = emptyList(),
    val pageUrl: String? = null,
    /** The nearby TV that is connected. It takes photos, but it is chosen elsewhere to play on. */
    val nearby: ScreenTarget? = null,
)

private val NO_NEARBY: StateFlow<String?> = MutableStateFlow(null)

private val NOWHERE_ELSE: StateFlow<PlaysOn?> = MutableStateFlow(null)

private val NO_CONNECTION: StateFlow<NearbyConnection?> = MutableStateFlow(null)

private val NOTHING_GONE: StateFlow<WentAway?> = MutableStateFlow(null)

/**
 * [itemId] is on the phone, paused, at [atMs]: the last place that was heard on [device]. One that [wasOver] there does
 * not wait for anybody: nothing is told or saved, but it must not start here either.
 */
public data class WentAway(
    public val device: String,
    public val itemId: MediaItemId,
    public val atMs: Long,
    public val wasOver: Boolean,
    public val count: Int,
)

private val NO_MISS: StateFlow<NearbyMiss?> = MutableStateFlow(null)

public data class NearbyConnection(public val deviceId: String, public val count: Int)

public data class NearbyMiss(public val deviceId: String, public val count: Int)
