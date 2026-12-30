package com.dewijones92.totum.video

import com.dewijones92.totum.common.AudioTrackTag
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.data.history.PlayHistoryStore
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.domain.DecodeCandidate
import com.dewijones92.totum.domain.DecodeLimits
import com.dewijones92.totum.domain.LinkRung
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PictureCeiling
import com.dewijones92.totum.domain.PictureRung
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayRoute
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asAShortIfItIsOne
import com.dewijones92.totum.domain.listensWithThePictureOff
import com.dewijones92.totum.domain.pictureForSwitching
import com.dewijones92.totum.domain.titleIsKnown
import com.dewijones92.totum.domain.withStreamFrom
import com.dewijones92.totum.innertube.history.YouTubeWatchHistory
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.VideoRung
import com.dewijones92.totum.ytdlp.isDurableAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * The one place a video goes from "a watch URL" to "playing", and the owner of
 * the current video's selectable qualities. Streaming URLs expire, so a video
 * is resolved through the shared [VideoResolver] at play time; a downloaded
 * copy skips resolution entirely. Every entry point that plays a video — the
 * Videos feed, Search, a channel page — uses this, so the resolve-then-play
 * decision and quality switching live once.
 */
// The count is this class's legitimate surface: play / play-local / describe, the mode and quality
// and audio-track switches, and the two small queries the queue and the preloader ask it. Splitting
// it would put the "which stream plays" decision somewhere other than the class that plays it, which
// is the duplication `urlThatWouldPlay` exists to remove. The cap deliberately does not move into
// StreamChoices: that class documents itself as what the USER chose, not what the network allows.
@Suppress("TooManyFunctions")
class VideoPlaybackLauncher(
    private val resolver: VideoResolver,
    private val playback: PlaybackController,
    private val watchHistory: YouTubeWatchHistory,
    private val playHistory: PlayHistoryStore,
    /** Max video height to auto-pick for the current network (a cap); default: no cap. */
    private val preferredMaxHeight: () -> Int = { Int.MAX_VALUE },
    /**
     * Whether playback should be audio-only right now — the resolved playback mode
     * (Auto having already been turned into audio-or-video by whoever knows about the
     * network). Consulted in exactly one place, so the mode covers every entry point.
     */
    private val audioPreferred: (MediaItem) -> Boolean = { false },
    /**
     * The quality and audio track the user picked by hand, carried to the next video.
     *
     * Shared with the resolver, which is where the audio half has to be applied — see
     * [StreamChoices].
     */
    private val choices: StreamChoices = StreamChoices(),
    /**
     * Told what every play resolved to, once, so the queue row that asked can learn the title, date
     * and author it was queued without (a link shared by its id knows none of them).
     */
    private val onResolved: (MediaItem) -> Unit = {},
    private val background: CoroutineScope? = null,
    private val onPlayBegun: () -> Unit = {},
    val captionsBeside: CaptionsBeside = CaptionsBeside(),
    private val playedOn: () -> PlayedOn? = { null },
    private val playbackSpeed: () -> Float = { 1f },
    private val decodeLimits: DecodeLimits = DecodeLimits(),
    private val onDecodeLimitsLearned: (DecodeLimits) -> Unit = {},
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val onPictureChosen: (itemId: String, played: Int?, remembered: Int?) -> Unit = { _, _, _ -> },
    link: () -> LinkNow? = { null },
) {
    private val failedHere = PicturesThatFailed()
    private val ceilings = PictureCeilings(choices, preferredMaxHeight, ::deviceCeiling, link, clockMs, failedHere)

    /** The current video's quality options and which one is playing. */
    data class QualityState(
        val options: List<VideoQuality> = emptyList(),
        val selectedId: String? = null,
        /** True when an audio-only stream exists, so "Listen" mode is offered. */
        val canListen: Boolean = false,
        /** True while playing audio-only ("Listen"); the toggle then offers "Watch". */
        val listening: Boolean = false,
        /** Selectable audio tracks, best-first; empty when the video offers no choice. */
        val audioTracks: List<AudioTrackTag> = emptyList(),
        /** The track playing — null until one is chosen by hand, meaning "the preferred one". */
        val audioLanguage: String? = null,
        val atMostThere: Int? = null,
        /** It was looked up at YouTube, so Fast start had a say in how. */
        val streamsFromYouTube: Boolean = false,
    )

    private val _quality = MutableStateFlow(QualityState())
    val quality: StateFlow<QualityState> = _quality

    /** The last resolved video, kept so a quality switch replays without re-extracting. */
    private var current: VideoResolver.Resolved? = null

    /** Its watch URL, which is what the resolver is keyed by — needed to re-pick audio tracks. */
    private var currentWatchUrl: HttpUrl? = null

    /**
     * Which play request is the current one. Only the newest may actually start playback.
     *
     * An extraction takes 5–11 seconds on a real phone, and taps arrive during it. The resolver
     * already de-duplicates the *extraction* — a second caller joins the first rather than
     * running it again — but every joined caller then went on to play. Report 0.1.383: three
     * taps four seconds apart while an 11-second extraction ran, and when it landed the same
     * video was handed to the player **three times in 81ms**, with three `beginSession` calls to
     * YouTube. A tap on a *different* video during a resolve is the worse version of the same
     * thing: the older request would start playing over the newer one.
     *
     * Atomic because [beginPlay] is now called by the queue as well, from its own coroutine.
     */
    private val latestRequest = AtomicLong()

    /**
     * Claims the newest play, returning the token to hand back to [play].
     *
     * Public because the counter has to cover **every** route, not just this class's. A play that
     * reaches a downloaded file goes straight to the controller and never touches the launcher, so
     * while the counter was private a route to disk left an older streaming resolve believing it
     * was still wanted. Report 0.1.390: a twelve-second extraction landed ten seconds after the
     * same item had started playing from `/data/…/3138547848.media`, dropped the file, streamed a
     * URL that answered 403, and cost 41 seconds of buffering nobody could have escaped.
     */
    fun beginPlay(): Long {
        onPlayBegun()
        return latestRequest.incrementAndGet()
    }

    /** For a route looked up outside this class. As in [play], a play that took over is no failure of this one. */
    fun supersededWhileLookedUp(id: MediaItemId, request: Long): Boolean {
        val newer = latestRequest.get() - request
        if (newer > 0) {
            Diag.log(
                "playback",
                "dewidebug dropping the play of ${id.value} — $newer newer request(s) arrived while it was looked up",
            )
        }
        return newer > 0
    }

    /** Whether [watchUrl] was looked up already, so that playing it asks YouTube nothing. */
    suspend fun isLookedUp(watchUrl: HttpUrl): Boolean =
        resolver.heldLookup(watchUrl, "may it play while YouTube asks to wait") != null

    /** Drops any cached resolution for [watchUrl] — see [VideoResolver.forget]. */
    fun forgetResolved(watchUrl: HttpUrl) {
        resolver.forget(watchUrl)
    }

    /** Plays an already-downloaded file — no re-resolution, and no quality choice (it's one merged file). */
    fun playLocal(
        item: MediaItem,
        localPath: String,
        skipSegments: List<SkipSegment> = emptyList(),
        startPositionMs: Long = 0,
        kind: MediaKind = MediaKind.VIDEO,
        audioOnly: Boolean = false,
        picture: Picture = if (kind == MediaKind.VIDEO) Picture.YES else Picture.NO,
        subtitles: List<SubtitleTrack> = emptyList(),
    ) {
        beginPlay()
        current = null
        currentWatchUrl = null
        _quality.value = switchState(picture, audioOnly)
        Diag.log(
            "playback",
            "${item.id.value} plays from disk [picture=$picture listening=$audioOnly " +
                "savedCaptions=${subtitles.joinToString { it.languageCode }.ifEmpty { "none" }}]",
        )
        playback.play(
            item,
            kind,
            skipSegments = skipSegments,
            localPath = localPath,
            subtitles = subtitles,
            startPositionMs = startPositionMs,
            audioOnly = audioOnly,
        )
    }

    suspend fun playStream(
        route: PlayRoute.AudioStream,
        queued: PlayableItem,
        startPositionMs: Long,
        listening: Boolean,
        request: Long,
    ) {
        val item = route.playable.item
        val picture = queued.pictureForSwitching
        val withoutPicture = queued.listensWithThePictureOff(route, listening)
        current = null
        currentWatchUrl = null
        _quality.value = switchState(picture, listening)
        Diag.log(
            "playback",
            "${item.id.value} streams directly [picture=$picture listening=$listening " +
                "pictureTrackOff=$withoutPicture streamHasPicture=${route.picture}]",
        )
        val subtitles = captionsBeside.of(route, queued, withoutPicture)
        if (request != latestRequest.get()) {
            Diag.log(
                "playback",
                "dewidebug dropping the stream of ${item.id.value} — ${latestRequest.get() - request} newer " +
                    "request(s) arrived while its subtitles were fetched",
            )
            return
        }
        playback.play(
            item,
            queued.pillar,
            skipSegments = emptyList(),
            subtitles = subtitles,
            startPositionMs = startPositionMs,
            audioOnly = withoutPicture,
            picture = route.picture,
        )
    }

    private fun VideoResolver.Resolved.castLadder(): List<VideoRung> = ladderForADevice(atMostThere())

    /** The height picked by hand while the device that plays now played. Null for no limit, and on this phone. */
    fun atMostThere(): Int? = choices.atMostOn(playback.castDevice.value)

    private fun switchState(picture: Picture, listening: Boolean) =
        QualityState(canListen = picture == Picture.YES, listening = listening && picture != Picture.NO)

    /**
     * Resolves [watchUrl] to its display metadata without playing — so a bare link can be
     * put in the queue with a real title. Costs one extra resolve, which is why only the
     * share-target uses it; every other caller already holds a [MediaItem].
     */
    suspend fun describe(watchUrl: HttpUrl, sourceId: SourceId): MediaItem? =
        resolver.resolve(watchUrl, sourceId, asked = "describe")?.item?.copy(mediaUrl = watchUrl)?.asAShortIfItIsOne()

    /**
     * Resolves [watchUrl] to a playable stream (with its skip segments and
     * quality ladder) and plays the default quality. Returns false when the
     * video can't be resolved (private, removed, geo-blocked, …).
     *
     * [request] is the caller's claim on being the newest play, from [beginPlay]. Pass it when
     * the caller may reach the player by some *other* route as well — the queue does — so that
     * route also supersedes a resolve still in flight here. Defaulted for callers that cannot.
     */
    suspend fun play(
        listing: MediaItem,
        watchUrl: HttpUrl,
        startPositionMs: Long = 0,
        request: Long = beginPlay(),
        /**
         * Forces the sound-only stream, whatever the playback mode says.
         *
         * The caller knows something the mode does not: this item's PICTURE has already been refused.
         * Without it the sound-only rescue was undone by the very next route -- the mode was VIDEO, so
         * `audioPreferred()` said no, and the item flapped between audio that worked and video that
         * 403'd, at a 10-14 second extraction per cycle (0.1.437, "tennis video not working????").
         */
        audioOnly: Boolean = false,
        forceVideo: Boolean = false,
    ): Boolean = play(Attempt(listing, watchUrl, startPositionMs, request, audioOnly, forceVideo)) {
        // `asked` names WHO wanted this, because a report showed one video extracted four
        // times in thirty seconds and the log could not say by whom.
        resolver.resolve(watchUrl, listing.sourceId, asked = "play", titleKnown = listing.titleIsKnown)
    }

    /**
     * Plays [listing] using SABR, for when its ordinary stream URLs have been refused.
     *
     * The same play as any other — same claim on the newest request, same history, same watch-session
     * bookkeeping — differing only in HOW it resolves. Sharing one body rather than growing a second
     * play path is the point: a rescue that skipped the bookkeeping would leave the picture working and
     * the history, tracking and quality state quietly wrong.
     */
    suspend fun playAsRescue(listing: MediaItem, watchUrl: HttpUrl, startPositionMs: Long = 0): Boolean =
        play(Attempt(listing, watchUrl, startPositionMs, beginPlay(), audioOnly = false)) {
            resolver.resolveAsRescue(watchUrl, listing.sourceId)
        }

    suspend fun arm(listing: MediaItem, watchUrl: HttpUrl, audioOnly: Boolean): Boolean {
        val titleKnown = listing.titleIsKnown
        val extracted = resolver.resolve(watchUrl, listing.sourceId, asked = "arm", titleKnown = titleKnown) ?: run {
            Diag.log("gapless", "not arming ${listing.id.value}: it did not resolve")
            return false
        }
        val resolved = extracted.copy(item = listing.withStreamFrom(extracted.item))
        val chosen = ceilings.starts(resolved)
        val (url, audioUrl) = resolved.audioOnlyUrl?.takeIf { audioOnly }?.let { it to null }
            ?: streamsThatWouldPlay(resolved, chosen)
            ?: run {
                Diag.log("gapless", "not arming ${listing.id.value}: nothing playable in its resolution")
                return false
            }
        Diag.log("gapless", "dewidebug ${listing.id.value} armed ${armedPick(resolved, url, chosen, audioOnly)}")
        val wantsPicture = !audioOnly && !audioPreferred(listing)
        playback.armNext(
            resolved.item.copy(mediaUrl = url),
            skipSegments = resolved.skipSegments,
            audioUrl = audioUrl,
            subtitles = captionsFor(resolved, url),
            audioOnly = !wantsPicture,
            videoLadder = if (wantsPicture) resolved.castLadder() else emptyList(),
            pinnedPicture = chosen?.pinnedPicture.takeIf { wantsPicture },
        )
        return true
    }

    private fun armedPick(
        resolved: VideoResolver.Resolved,
        url: HttpUrl,
        chosen: VideoQuality?,
        pictureRefused: Boolean,
    ): String {
        if (url == resolved.audioOnlyUrl) {
            val listening = audioPreferred(resolved.item)
            return "as sound only (picture refused earlier=$pictureRefused, listening mode=$listening) " +
                whyThisQuality(resolved)
        }
        return "as ${pictureLine(resolved, chosen)}"
    }

    private fun pictureLine(resolved: VideoResolver.Resolved, chosen: VideoQuality?): String =
        "${chosen?.label ?: "default"}" + (chosen?.codec?.let { " $it" } ?: "") +
            " ${chosen?.rung?.text ?: "no rung"} ${whyThisQuality(resolved)}"

    /** One play's inputs, grouped so the shared body does not need a six-argument signature. */
    private data class Attempt(
        val listing: MediaItem,
        val watchUrl: HttpUrl,
        val startPositionMs: Long,
        val request: Long,
        val audioOnly: Boolean,
        val forceVideo: Boolean = false,
    )

    private suspend fun play(
        attempt: Attempt,
        resolve: suspend () -> VideoResolver.Resolved?,
    ): Boolean {
        val listing = attempt.listing
        val watchUrl = attempt.watchUrl
        val startPositionMs = attempt.startPositionMs
        val request = attempt.request
        val audioOnly = attempt.audioOnly
        val extracted = withContext(PoliteGate.interactive()) { resolve() } ?: run {
            val superseded = request != latestRequest.get()
            if (superseded) Diag.log("playback", "${listing.id.value} did not resolve; a newer play took over")
            return superseded
        }
        if (request != latestRequest.get()) {
            // True rather than false: something IS playing, just not this. Returning false makes
            // an auto-advance treat the item as unplayable and skip to the NEXT one, which would
            // have it fighting whatever the user just chose.
            Diag.log(
                "playback",
                "dropping the play of ${listing.id.value} — ${latestRequest.get() - request} newer " +
                    "request(s) arrived while it resolved",
            )
            return true
        }
        // The listing's facts kept, ONCE, here — so every path below (a quality switch, Listen
        // mode, a stall replay) carries the view count and publication date without knowing it
        // has to. A resolution has nothing to say about either, and all three resolver paths
        // build a fresh item with `publishedAt = null`, so this is where they would otherwise be
        // lost for good. See MediaItem.withStreamFrom.
        val resolved = extracted.copy(item = listing.withStreamFrom(extracted.item))
        current = resolved
        currentWatchUrl = watchUrl
        onResolved(resolved.item)
        // Record the play against the stable watch URL (streaming URLs expire), so
        // a history replay re-resolves through this same launcher.
        playHistory.record(
            PlayableItem(resolved.item.copy(mediaUrl = watchUrl), PlayHandle.Video(watchUrl)),
            playedOn(),
        )
        // Fetches this video's account-bearing tracking URLs so progress can sync to
        // YouTube. Deliberately NOT the ones the extractor returned: those come from an
        // unauthenticated session and credit nobody (see HttpYouTubeWatchHistory).
        val videoId = resolved.item.id.value
        if (background != null) {
            Diag.log("yt-sync", "$videoId opening the account session alongside playback")
            background.launch { watchHistory.beginSession(videoId) }
        } else {
            watchHistory.beginSession(videoId)
        }
        // One place decides audio vs video, so the mode holds no matter which screen
        // started playback. A one-off "watch this" is expressed by [watch].
        // startPositionMs on BOTH branches. The audio branch dropped it, so a rescue that asked to
        // resume an hour in restarted from zero whenever the mode was audio -- which every diagnostics
        // report from Dewi's phone says it is.
        val soundWanted = audioOnly || (!attempt.forceVideo && audioPreferred(listing))
        if (soundWanted) {
            if (audioOnly) {
                Diag.log(
                    "playback",
                    "${resolved.item.id.value} plays as sound only — its picture was refused earlier",
                )
            }
            if (resolved.audioOnlyUrl == null) {
                playVideoQuality(resolved, startPositionMs, audioOnly = true)
            } else {
                listen(startPositionMs)
            }
        } else {
            playVideoQuality(resolved, startPositionMs)
        }
        return true
    }

    /**
     * True when the item is ONE stream carrying everything — a torrent file, a podcast
     * enclosure — so there is no audio track to switch to and no quality ladder to move within.
     * Switching modes on one of these can only reload what is already playing.
     */
    private val VideoResolver.Resolved.isOneStream: Boolean
        get() = audioOnlyUrl == null && qualities.isEmpty()

    /**
     * The height you last picked by hand, within the network's cap; the best the cap allows if you
     * have not picked one. ONE call site for the ladder, so [urlThatWouldPlay] cannot drift from
     * what [playVideoQuality] does.
     */
    private fun chosenQuality(resolved: VideoResolver.Resolved): VideoQuality? =
        ceilings.wouldStart(resolved)

    private fun deviceCeiling(resolved: VideoResolver.Resolved): PictureCeiling? {
        val cap = preferredMaxHeight()
        val offered = resolved.qualities.filter { it.height <= cap }
            .flatMap { it.frameRateRungs }
            .map { DecodeCandidate(it.decodedAs, it.rung) }
        return decodeLimits.ceilingFor(offered, playbackSpeed(), clockMs())
    }

    fun pictureCeilingOf(mediaId: String): PictureCeiling? = ceilings.ofTheJudge(mediaId)

    fun decodeLimitsExplained(): String = decodeLimits.explain(playbackSpeed(), clockMs())

    private fun whyThisQuality(resolved: VideoResolver.Resolved): String {
        val offered = resolved.qualities.joinToString("/") { quality ->
            quality.frameRateRungs.joinToString("|") { it.rung.text }
        }
        val cap = preferredMaxHeight().takeIf { it != Int.MAX_VALUE }?.let { "${it}p" } ?: "none"
        val remembered = choices.height?.let { "${it}p" } ?: "none"
        val ceiling = ceilings.ofTheJudge(resolved.item.id.value)?.text ?: "none"
        val link = ceilings.ofTheLink(resolved.item.id.value)?.text ?: "none"
        val speed = playbackSpeed()
        val device = decodeLimits.explain(speed, clockMs())
        return "[offered=${offered.ifEmpty { "none" }} networkCap=$cap remembered=$remembered " +
            "pictureCeiling=$ceiling linkCeiling=$link speed=${speed}x deviceLimits=$device]"
    }

    private fun liveChoice(resolved: VideoResolver.Resolved, chosen: VideoQuality?): String {
        val pinned = chosen?.pinnedPicture ?: return ""
        val limits = listOfNotNull(
            choices.height?.let { "remembered=${it}p" },
            preferredMaxHeight().takeIf { it != Int.MAX_VALUE }?.let { "networkCap=${it}p" },
            ceilings.ofTheJudge(resolved.item.id.value)?.let { "pictureCeiling=${it.text}" },
            deviceCeiling(resolved)?.let { "deviceLimits=${it.text}" },
            ceilings.ofTheLink(resolved.item.id.value)?.let { "link=${it.text}" },
        )
        val because = limits.joinToString(" ").ifEmpty { "nothing limits it, so the tallest offered" }
        return " [live manifest: chose=${pinned.text} because $because; pinned in the player's track selection " +
            "(it steps down through the picture judge or the link's); a TV, if cast, is handed the whole manifest " +
            "and picks its own]"
    }

    /**
     * The stream [resolved] would be played from if it were played right now.
     *
     * Exists for the preloader, which has to hold the bytes the player will ask for and was
     * guessing: it nominated `resolved.item.mediaUrl` while this class plays the ladder's pick, so
     * on any video with a ladder the two disagreed and the preload was thrown away. Report 0.1.390
     * counted `preloadsWasted = 12` out of twelve — around 30 seconds of 1080p fetched and dropped
     * per item — and 0.1.359 had already logged the mismatch as "itag 18 held, itag 399 played"
     * without it being read as a bug.
     *
     * A `null` means the resolution produced nothing playable, so there is nothing to hold.
     */
    fun urlThatWouldPlay(resolved: VideoResolver.Resolved): HttpUrl? = streamsThatWouldPlay(resolved)?.first

    fun captionsFor(resolved: VideoResolver.Resolved, url: HttpUrl): List<SubtitleTrack> =
        if (url == resolved.audioOnlyUrl) emptyList() else resolved.subtitles

    fun streamsThatWouldPlay(resolved: VideoResolver.Resolved): Pair<HttpUrl, HttpUrl?>? =
        streamsThatWouldPlay(resolved, chosenQuality(resolved))

    private fun streamsThatWouldPlay(
        resolved: VideoResolver.Resolved,
        chosen: VideoQuality?,
    ): Pair<HttpUrl, HttpUrl?>? {
        val audioOnly = resolved.audioOnlyUrl
        return when {
            // The cheap stream when listening: an audio-only track is a fraction of the video's size,
            // and holding the picture for a mode that will not show it spends the data twice over.
            audioPreferred(resolved.item) && audioOnly != null -> audioOnly to null
            else -> chosen?.let { it.videoUrl to it.audioUrl }
                ?: resolved.item.mediaUrl?.let { it to null }
        }
    }

    /** Plays [resolved] as video at the best allowed quality — the shared play/"Watch" path. */
    private fun playVideoQuality(
        resolved: VideoResolver.Resolved,
        startPositionMs: Long = 0,
        audioOnly: Boolean = false,
    ) {
        // Every hand-off to the player claims the newest play, so "Watch" and a quality change
        // supersede a resolve still in flight just as a fresh tap does.
        beginPlay()
        // Falls back to the reliable muxed default when nothing qualifies (or there are no ladders).
        val chosen = ceilings.starts(resolved)
        onPictureChosen(resolved.item.id.value, chosen?.height, choices.height)
        val selected = chosen?.id ?: resolved.qualities.firstOrNull { it.videoUrl == resolved.item.mediaUrl }?.id
        _quality.value = QualityState(
            options = resolved.qualities,
            selectedId = selected.takeUnless { audioOnly },
            canListen = true,
            listening = audioOnly,
            audioTracks = resolved.audioTracks,
            audioLanguage = resolved.audioLanguage,
            atMostThere = atMostThere(),
            streamsFromYouTube = true,
        )
        // The one line that says, after the fact, WHICH LANGUAGE was handed to the player. The
        // resolve line could not: it named the audio-only pick while a muxed stream chosen by a
        // different rule was what played (report 0.1.373, an English talk in German).
        Diag.log(
            "playback",
            "${resolved.item.id.value} stream ${pictureLine(resolved, chosen)}" +
                " audio ${(chosen?.audio ?: AudioTrackTag.Unknown).label}" +
                (if (chosen?.audioUrl != null) " (merged)" else " (one stream)") +
                (if (audioOnly) " [dewidebug picture track off]" else "") +
                "; ${resolved.audioTracks.size} track(s) offered" + liveChoice(resolved, chosen) +
                // Whether the URLs about to play have been through the `n` solve. Without this a
                // report cannot tell "it stopped a minute in" apart from "it was never going to
                // play past a minute", and those have completely different fixes. YouTube's
                // enforcement is inconsistent — the same video serves a deep range on one resolve
                // and refuses it on the next — so the only way to know which happened on his phone
                // is to record what we were handed. See MediaFormat.isDurable.
                " [durable video=${chosen?.videoUrl?.solvedN()} audio=${chosen?.audioUrl?.solvedN()}]",
        )
        if (chosen != null) {
            playback.play(
                resolved.item.copy(mediaUrl = chosen.videoUrl),
                skipSegments = resolved.skipSegments,
                audioUrl = chosen.audioUrl,
                subtitles = resolved.subtitles,
                startPositionMs = startPositionMs,
                audioOnly = audioOnly,
                videoLadder = if (audioOnly) emptyList() else resolved.castLadder(),
                pinnedPicture = chosen.pinnedPicture.takeUnless { audioOnly },
            )
        } else {
            playback.play(
                resolved.item,
                skipSegments = resolved.skipSegments,
                subtitles = resolved.subtitles,
                startPositionMs = startPositionMs,
                audioOnly = audioOnly,
            )
        }
    }

    /** Whether the stream looked up last is that of [id], so that its other qualities and its sound are at hand. */
    fun holds(id: MediaItemId): Boolean = current?.item?.id == id

    /**
     * Switches the current video to audio-only ("Listen") — replays the same
     * item with just the audio stream, so there's no video track (the player
     * shows artwork) and far less data is used. Replays from the saved position.
     * No-op if nothing is resolved or there's no audio-only stream.
     */
    /**
     * Switches to the sound alone and says whether it could.
     *
     * Recovery needs the ANSWER, not just the attempt: with no audio-only stream there is nothing to
     * fall back to and the item has to be abandoned, and a `Unit`-returning [listen] cannot tell the
     * two apart. Same call, same rules — this only reports the outcome.
     */
    fun listenIfPossible(expected: MediaItemId, fromMs: Long): Boolean {
        val resolved = current ?: return false
        // WHOSE audio. `current` is the last video this launcher resolved and is cleared only by
        // playLocal, so after a podcast play it still holds the video before it. Asking only "is there
        // an audio-only URL" therefore answered yes for the WRONG item, and the caller played it. The
        // pillar guard in PlaybackQueue catches the known route; this catches every future one.
        if (resolved.item.id != expected) {
            Diag.log(
                "playback",
                "not listening: asked for ${expected.value} but the launcher holds " +
                    "${resolved.item.id.value}, so there is no audio-only stream for the right item",
            )
            return false
        }
        if (resolved.audioOnlyUrl == null) return false
        listen(fromMs)
        return true
    }

    /**
     * Where playback has got to — the position every switch must resume from.
     *
     * ONE definition, because there were four callers and only `listen` passed anything: `selectQuality`
     * called `play` with no start position, and `watch` and `selectAudioTrack` both took
     * `playVideoQuality`'s default of 0. So nudging the quality 40 minutes into something started it
     * again. Named rather than repeated inline so a fifth switch cannot quietly omit it.
     */
    private fun whereWeAre(): Long {
        val state = playback.state.value ?: return 0
        // A FINISHED item goes back to the start. Media3PlaybackController treats any non-zero start
        // position as "the caller knows better, skip the progress store" -- and the store is where the
        // restart-when-finished rule lives. An ended item's positionMs is sticky at roughly its duration
        // because the ticker stops, so carrying it re-prepared the item at its own end, where it
        // instantly ended again; with autoplay on, that second Ended makes the advancer skip an extra
        // item. The old `startPositionMs = 0` was the mechanism, not an oversight.
        if (state.hasEnded) {
            Diag.log("playback", "${state.itemId?.value ?: "item"} has ended; a switch restarts it")
            return 0
        }
        return state.positionMs
    }

    fun listen(fromMs: Long = whereWeAre()) {
        val resolved = current ?: run {
            Diag.log(
                "playback",
                "listen: no video resolved here (e.g. a downloaded copy is playing); the mode change re-routes it",
            )
            return
        }
        val audio = resolved.audioOnlyUrl ?: run {
            if (_quality.value.listening && playback.state.value?.itemId == resolved.item.id) {
                Diag.log("playback", "dewidebug ${resolved.item.id.value} already listening with picture off")
                return
            }
            Diag.log(
                "playback",
                "dewidebug ${resolved.item.id.value} has no audio-only stream; listening with picture track off",
            )
            playVideoQuality(resolved, fromMs, audioOnly = true)
            return
        }
        // Claimed like any other play: switching to Listen by hand has to supersede a resolve
        // still in flight, or that resolve lands seconds later and puts the picture back.
        beginPlay()
        // canListen is TRUE here by construction (the audio-only URL was just found) — and must be
        // written, not inherited: an item that STARTS in listen mode came through the reset
        // `QualityState()` with canListen=false, and the full player's Listen/Watch toggle hides when
        // it is false, so there was no way back to the picture.
        _quality.update { it.copy(selectedId = null, listening = true, canListen = true) }
        Diag.log(
            "playback",
            "${resolved.item.id.value} listening — audio track ${resolved.audioLanguage ?: "preferred"}"
        )
        // FROM WHERE YOU WERE. This passed no start position and began again at zero, while the
        // doc above claimed it replayed from the saved position — mild when toggling Listen on a
        // short video, and the reason a rescue of an hour-deep seek threw the hour away.
        playback.play(
            resolved.item.copy(mediaUrl = audio),
            skipSegments = resolved.skipSegments,
            subtitles = resolved.subtitles,
            startPositionMs = fromMs,
            audioOnly = true,
        )
    }

    /**
     * Switches the current video to another audio language, replaying from where it is.
     *
     * Every stream is re-picked for that language, not just the audio one: on YouTube's HLS
     * manifest the language is baked into the muxed variant, so choosing a track that only
     * swapped the merge partner would leave a muxed stream still speaking the old one.
     *
     * No-op — and said out loud — when nothing is playing or the video's formats are no longer
     * held, because a silent no-op on a menu tap is indistinguishable from a broken menu.
     */
    suspend fun selectAudioTrack(languageCode: String) {
        val request = beginPlay()
        val watchUrl = currentWatchUrl ?: run {
            Diag.log("playback", "no video is resolved; cannot switch to audio track $languageCode")
            return
        }
        val listing = current?.item
        // Remembered BEFORE the re-pick, so the next video resolves in this language too — the
        // resolver chooses streams before the launcher ever sees them.
        choices.chooseAudio(languageCode)
        val repicked = resolver.selectAudioLanguage(watchUrl, languageCode) ?: run {
            Diag.log("playback", "audio track $languageCode not applied; keeping the current track")
            return
        }
        if (request != latestRequest.get()) {
            // Re-picking a language re-extracts, so this waits as long as a first resolve does.
            Diag.log("playback", "dropping the $languageCode switch — something newer started while it re-picked")
            return
        }
        // The listing's facts survive the re-pick exactly as they do a first resolve.
        val resolved = if (listing == null) repicked else repicked.copy(item = listing.withStreamFrom(repicked.item))
        current = resolved
        Diag.log("playback", "${resolved.item.id.value} audio track -> $languageCode")
        // From where you are, on both branches: switching language mid-video is exactly when a restart
        // is most annoying, because you switched BECAUSE you were listening to it.
        val at = whereWeAre()
        when {
            !_quality.value.listening -> playVideoQuality(resolved, at)
            resolved.audioOnlyUrl == null -> playVideoQuality(resolved, at, audioOnly = true)
            else -> listen(at)
        }
    }

    /** Whether an address carries a solved `n`, in either of the two spellings YouTube uses. */
    private fun HttpUrl.solvedN(): Boolean = isDurableAddress(value)

    /** Leaves "Listen" (audio-only) and returns to watching the video, at the saved position. */
    fun watch() {
        val resolved = current ?: run {
            Diag.log(
                "playback",
                "watch: no video resolved here (e.g. a downloaded copy is playing); the mode change re-routes it",
            )
            return
        }
        if (resolved.isOneStream && !_quality.value.listening) {
            // Nothing to switch TO. A torrent is a single file carrying both tracks, so
            // re-preparing it changes nothing except losing your place — measured 2026-08-02,
            // report 0.1.317: toggling the mode on a Pond Show episode restarted it at 20ms
            // from 5876ms, every time, and the video decoded on regardless because there is
            // only the one stream. Silence beats a pointless restart.
            Diag.log("playback", "${resolved.item.id.value} has one stream; staying where it is")
            return
        }
        playVideoQuality(resolved, whereWeAre())
    }

    /** Sends the video again with the best picture up to [height], or the best there is without one. */
    fun sendAtMost(height: Int?) {
        val resolved = current ?: return
        val device = playback.castDevice.value ?: return
        choices.chooseHeightOn(device, height)
        _quality.update { it.copy(listening = false, atMostThere = height) }
        val onThePhone = playingQuality(resolved) ?: resolved.qualities.firstOrNull() ?: return
        playQuality(resolved, onThePhone)
    }

    suspend fun followTheDevice(): Unit = playback.castDevice.collect(choices::playsOn)

    /**
     * Switches the current video to another quality, replaying from where it
     * is now (the playback controller restores the saved position). No-op if
     * nothing is playing or the id is unknown.
     */
    fun selectQuality(id: String) {
        val resolved = current ?: return
        val quality = resolved.qualities.firstOrNull { it.id == id } ?: return
        if (playback.castDevice.value != null) return sendAtMost(quality.height)
        // Remembered, so the next video in the queue opens at the height you asked for.
        choices.chooseHeight(quality.height)
        val dropped = ceilings.forget(resolved.item.id.value)
        failedHere.forget()
        Diag.log(
            "playback",
            "${resolved.item.id.value} quality picked by hand: ${quality.rung.text} " +
                "(automatic picture ceiling ${dropped?.text ?: "none"} dropped) ${whyThisQuality(resolved)}",
        )
        val networkCap = preferredMaxHeight()
        if (networkCap != Int.MAX_VALUE && quality.height > networkCap) {
            Diag.log(
                "playback",
                "dewidebug ${resolved.item.id.value} hand-picked ${quality.height}p above the network cap " +
                    "${networkCap}p; allowed, a hand pick is deliberate",
            )
        }
        _quality.update { it.copy(selectedId = id, listening = false) }
        playQuality(resolved, quality)
    }

    /**
     * Steps the picture of [mediaId] down one rung because it stopped drawing while the sound played,
     * replaying from where it is, and returns the rung now playing, or null when it did not step.
     *
     * Never calls [StreamChoices.chooseHeight]: the drop belongs to this video alone, and the height
     * you chose by hand and the network cap are left exactly as they were.
     */
    fun stepPictureDown(mediaId: String, idleMs: Long, why: String, decoderSpeed: Float? = null): PictureRung? =
        stepDown(mediaId, "idle=${idleMs}ms judge said: $why", fromMs = null, decoderSpeed) { offered, playing ->
            ceilings.lowerForTheJudge(mediaId, offered, playing, heightOnly = false)
        }

    fun stepOneHeightDown(mediaId: String, fromMs: Long, why: String): PictureRung? =
        stepDown(mediaId, "from=${fromMs}ms $why", fromMs = fromMs, decoderSpeed = null) { offered, playing ->
            ceilings.lowerForTheJudge(mediaId, offered, playing, heightOnly = true)
        }

    fun stepDownForLink(mediaId: String, kbps: Int?, why: String): PictureRung? {
        choices.height?.let { chosen ->
            Diag.log("playback", "$mediaId stays as it is though $why: ${chosen}p was picked by hand")
            return null
        }
        val measured = kbps?.let { "${it}kbps" } ?: "not measured"
        return stepDown(mediaId, "link $measured: $why", fromMs = null, decoderSpeed = null) { offered, playing ->
            ceilings.lowerForTheLink(mediaId, offered, playing, kbps)
        }
    }

    /**
     * Goes on with [id] from [fromMs] in another picture of the same stream, after a decoder here failed on the one
     * that played. Null when there is none, and then only its sound is left. What failed is not picked again until
     * [startsAfresh] or a height picked by hand.
     */
    fun playAnotherPicture(id: MediaItemId, fromMs: Long, why: String): VideoQuality? {
        val resolved = current
        val refusal = whyNotToStep(resolved, id.value)
        if (resolved == null || refusal != null) {
            Diag.log("playback", "dewidebug ${id.value} has no other picture to go on with: $refusal [$why]")
            return null
        }
        val failed = playingQuality(resolved)
        val mayTry = failed != null && failedHere.leaveOut(id.value, failed)
        val left = if (mayTry) ceilings.playsUnderWhatIsHeld(resolved) else null
        val next = left?.takeIf { it.height <= (failed?.height ?: 0) }
        Diag.warn(
            "playback",
            "dewidebug ${id.value}: a decoder here failed on ${failed?.inWords() ?: "a picture not in the ladder"}; " +
                (next?.let { "going on with ${it.inWords()} from ${fromMs}ms" } ?: "no other picture to go on with") +
                " ${whyThisQuality(resolved)} [$why]",
        )
        if (next == null) return null
        _quality.update { it.copy(selectedId = next.id) }
        playQuality(resolved, next, fromMs)
        return next
    }

    private fun VideoQuality.inWords(): String = "${rung.text} ${decodedAs ?: "codec not known"}"

    /** Every picture is worth a try again: an item is started anew, or its picture was asked for. */
    fun startsAfresh() = failedHere.forget()

    fun playingOnTheLink(mediaId: String): LinkRung? =
        current?.takeIf { whyNotToStep(it, mediaId) == null }?.let(::playingQuality)?.onTheLink

    private fun stepDown(
        mediaId: String,
        detail: String,
        fromMs: Long?,
        decoderSpeed: Float?,
        lower: (offered: List<LinkRung>, playing: PictureRung) -> PictureCeiling?,
    ): PictureRung? {
        val resolved = current
        val refusal = whyNotToStep(resolved, mediaId)
        if (refusal != null || resolved == null) {
            Diag.log("playback", "dewidebug picture stall on $mediaId not stepped: $refusal")
            return null
        }
        val held = ceilings.held(mediaId)
        val playingNow = playingQuality(resolved)
        val playing = playingNow?.rung
        if (playing != null && decoderSpeed != null) {
            learnDecodeLimit(playingNow.decodedAs, playing, decoderSpeed, mediaId)
        }
        val next = playing?.let { lower(ceilings.offered(resolved), it) }
        if (playing == null || next == null) {
            Diag.log(
                "playback",
                "dewidebug picture stall on $mediaId not stepped: ${playing?.text ?: "no rung"} is the lowest " +
                    "rung on offer ${whyThisQuality(resolved)} [$detail]",
            )
            return null
        }
        val quality = ceilings.playsUnderWhatIsHeld(resolved) ?: return null
        Diag.log(
            "playback",
            "dewidebug picture stall on $mediaId stepped down ${playing.text} -> ${quality.rung.text} " +
                "(ceiling ${held?.text ?: "none"} -> ${next.text}) ${whyThisQuality(resolved)} [$detail]",
        )
        _quality.update { it.copy(selectedId = quality.id) }
        playQuality(resolved, quality, fromMs ?: whereWeAre())
        return quality.rung
    }

    private fun learnDecodeLimit(codec: String?, rung: PictureRung, speed: Float, mediaId: String) {
        decodeLimits.noteStarved(codec, rung, speed, clockMs())
        onDecodeLimitsLearned(decodeLimits)
        Diag.log(
            "playback",
            "dewidebug device decode limit learned for $mediaId: ${DecodeLimits.familyOf(codec)} ${rung.text} " +
                "starved the decoder at ${speed}x (band ${DecodeLimits.speedBand(speed)}x), so this rung and " +
                "anything more demanding is refused at this speed or faster " +
                "[limits=${decodeLimits.explain(speed, clockMs())}]",
        )
    }

    private fun whyNotToStep(resolved: VideoResolver.Resolved?, mediaId: String): String? = when {
        resolved == null -> "nothing from this launcher is resolved"
        resolved.item.id.value != mediaId -> "the launcher holds ${resolved.item.id.value}, not $mediaId"
        _quality.value.listening -> "it is listening, so there is no picture to lower"
        resolved.isOneStream -> "it is one stream with no ladder to step within"
        else -> null
    }

    private fun playingQuality(resolved: VideoResolver.Resolved): VideoQuality? {
        val picked = ceilings.showable(resolved).firstOrNull { it.id == _quality.value.selectedId }
        val ceiling = ceilings.held(resolved.item.id.value)
        return when {
            picked == null -> ceilings.playsUnderWhatIsHeld(resolved)
            ceiling == null -> picked
            else -> picked.under(ceiling) ?: picked
        }
    }

    private fun playQuality(resolved: VideoResolver.Resolved, quality: VideoQuality, fromMs: Long = whereWeAre()) {
        playback.play(
            resolved.item.copy(mediaUrl = quality.videoUrl),
            skipSegments = resolved.skipSegments,
            audioUrl = quality.audioUrl,
            subtitles = resolved.subtitles,
            startPositionMs = fromMs,
            videoLadder = resolved.castLadder(),
            pinnedPicture = quality.pinnedPicture,
        )
    }
}
