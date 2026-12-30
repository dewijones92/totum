package com.dewijones92.totum.domain

import com.dewijones92.totum.common.toldToWait

/**
 * How far a [MediaItem] has got towards being available offline. One concept
 * for both pillars — a podcast enclosure and a video stream download the same
 * way as far as the rest of the app is concerned.
 */
public sealed interface DownloadState {

    public data object NotDownloaded : DownloadState

    public data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long?,
        val phase: DownloadPhase = DownloadPhase.Receiving,
        /** Null until the route has said which file it fetches. It is not kept over a restart. */
        val came: WhatCame? = null,
    ) : DownloadState {
        init {
            require(downloadedBytes >= 0) { "downloadedBytes must not be negative" }
            require(totalBytes == null || totalBytes >= downloadedBytes) {
                "totalBytes must be at least downloadedBytes when known"
            }
        }

        /** 0.0–1.0 when the total is known, else null (indeterminate). */
        public val fraction: Float?
            get() = totalBytes?.takeIf { it > 0 }?.let { (downloadedBytes.toFloat() / it).coerceIn(0f, 1f) }
    }

    /**
     * Complete and playable offline from [localPath].
     *
     * [audioOnly] marks a file fetched as audio only — what the queue's automatic
     * downloads take, since they exist so you can *listen* offline. It stops a later
     * request for the full video being mistaken for "already downloaded", and it is
     * **shown in the UI** as a distinct glyph (Dewi, 2026-07-25): with the queue fetching
     * audio automatically, most offline items are audio-only, so one glyph meaning both
     * "you can listen to this offline" and "you can watch this offline" is misleading.
     */
    public data class Downloaded(
        val localPath: String,
        val audioOnly: Boolean = false,
        val sponsorSegmentsCut: Boolean = false,
        val height: Int? = null,
        val pictureStoppedAt: StoppedAt? = null,
    ) : DownloadState {
        init {
            require(localPath.isNotBlank()) { "localPath must not be blank" }
            require(height == null || height > 0) { "height must be positive when known" }
        }
    }

    public data class Failed(
        val reason: String,
        val knownCause: DownloadFailureCause? = null,
        val askAgainAtMs: Long? = null,
    ) : DownloadState
}

/**
 * Whether asking again could ever succeed.
 *
 * The automatic queue downloader retried every failure on every queue change, so two
 * members-only videos in a 59-item queue were re-attempted on every launch, for days —
 * visible in every diagnostics report sent on 2026-07-28, wasting data and burying the
 * event trail in failures that were never going to resolve.
 *
 * Matched on the extractor's own words, unless the failure carries its cause. Deliberately
 * conservative: anything unrecognised is treated as transient and retried, since wrongly
 * giving up on a flaky connection is worse than one wasted request. A network blip, a 5xx or
 * a timeout says nothing about the content and must stay retryable.
 */
public val DownloadState.Failed.isPermanent: Boolean
    get() = cause == DownloadFailureCause.PERMANENT

/**
 * Whether the fetch reached YouTube and was **turned away** — so a different route could still get
 * the bytes.
 *
 * A third class alongside permanent and transient, because neither of those routes it correctly and
 * getting it wrong costs the whole download. Called transient, it is retried against the route that
 * just refused it, which can never work. Called permanent, the item is abandoned even though the app
 * can plainly fetch it another way.
 *
 * This is what broke everything on 2026-08-18: YouTube stopped serving the URLs yt-dlp can obtain
 * past the first megabyte, so every video download 403'd. `FallbackDownloadStrategy` held a working
 * second route the entire time and its `shouldFallBack = { it.isPermanent }` never once fired —
 * Dewi: *"cant play anything that i havent already downloaded"*.
 *
 * 404 is deliberately excluded: the bytes are gone rather than withheld, so a second route finds
 * nothing there either and trying costs a whole extra fetch to learn it.
 */
public val DownloadState.Failed.isRefusal: Boolean
    get() = cause == DownloadFailureCause.REFUSED || cause == DownloadFailureCause.TOLD_TO_WAIT

private val LINK_WAS_CUT =
    Regex("""\b\d+ bytes read\b|\bdownloaded \d+ bytes, expected \d+|\bcontent too short\b|\bbrought no new byte\b""")

/**
 * How a refusal reads, across the routes that can report one — yt-dlp's wording and a bare HTTP
 * status both appear in the wild.
 */
private val REFUSAL_MARKERS = listOf(
    "forbidden",
    ": gone",
)

private val REFUSED_STATUS =
    Regex("""\b(?:http(?:/[\d.]+)?(?: error)?|status(?: code)?|response code)[: ]+(?:403|410)\b""")

/**
 * Whether a failed fetch is worth trying by a **different route**.
 *
 * The one rule, named and unit-tested, rather than a lambda inlined at the wiring — because it was
 * exactly that lambda (`shouldFallBack = { it.isPermanent }`) which silently withheld a working
 * route for every 403 on 2026-08-18. A rule with a name and a test can be wrong once; a rule spelled
 * out at the call site is wrong until somebody re-reads the call site.
 *
 * Two reasons qualify, for opposite causes: [isPermanent] means *this account or route* can never
 * have it (members-only, age-gated) and another route holding credentials might; [isRefusal] means
 * the route was turned away for the bytes themselves and another route asks differently.
 *
 * A third, since ADR 345: the route had no sound by itself, or only a file far too big to be that sound.
 */
public val DownloadState.Failed.deservesAnotherRoute: Boolean
    get() = isPermanent || isRefusal || hadNoSoundOfItsOwn

/** Whether the route could only offer a film where the sound was asked for. */
public val DownloadState.Failed.hadNoSoundOfItsOwn: Boolean
    get() = cause == DownloadFailureCause.NO_SOUND_BY_ITSELF || cause == DownloadFailureCause.TOO_BIG_FOR_SOUND

public const val NO_SOUND_BY_ITSELF: String = "there is no sound by itself"

public const val NOT_FETCHED_BY_ITSELF: String = "so the film was not fetched"

/** The same in the words of ADR 345, which rows that failed before ADR 346 still have. */
private const val NOT_FETCHED_BY_ITSELF_BEFORE = "so it is not fetched by itself"

public const val NO_SMALLER_COPY: String = "there is no smaller copy of it"

public const val ONLY_ITS_SOUND: String = "only the sound of it was to be had, not the video"

private const val PICTURE_STOPPED = "the picture stopped at"
private val PICTURE_STOPPED_AT = Regex(Regex.escape(PICTURE_STOPPED) + " (\\d+) %")

private const val PICTURE_REFUSED = "YouTube stopped giving it"

public data class StoppedAt(public val percent: Int, public val refused: Boolean = false)

public fun pictureStopped(at: StoppedAt): DownloadState.Failed {
    val why = if (at.refused) PICTURE_REFUSED else "the connection kept dropping"
    return DownloadState.Failed("$PICTURE_STOPPED ${at.percent} % because $why")
}

public val DownloadState.Failed.pictureStoppedAt: StoppedAt?
    get() = PICTURE_STOPPED_AT.find(reason)?.groupValues?.get(1)?.toIntOrNull()
        ?.let { StoppedAt(it, refused = PICTURE_REFUSED in reason) }

public val DownloadState.Failed.saysNoSmallerCopy: Boolean get() = NO_SMALLER_COPY in reason

public enum class DownloadFailureCause {
    TOLD_TO_WAIT,
    PERMANENT,
    OUT_OF_SPACE,
    REFUSED,
    NETWORK,

    /** The sound was asked for, and this route has only films. */
    NO_SOUND_BY_ITSELF,

    /** The sound was asked for by the app itself, and the file is far too big to be that. */
    TOO_BIG_FOR_SOUND,
    OTHER,
}

public val DownloadState.Failed.cause: DownloadFailureCause
    get() = knownCause ?: causeReadFrom(reason.lowercase())

private fun causeReadFrom(text: String): DownloadFailureCause = when {
    toldToWait(text) -> DownloadFailureCause.TOLD_TO_WAIT
    NOT_FETCHED_BY_ITSELF in text || NOT_FETCHED_BY_ITSELF_BEFORE in text -> DownloadFailureCause.TOO_BIG_FOR_SOUND
    NO_SOUND_BY_ITSELF in text -> DownloadFailureCause.NO_SOUND_BY_ITSELF
    PERMANENT_MARKERS.any { it in text } -> DownloadFailureCause.PERMANENT
    OUT_OF_SPACE_MARKERS.any { it in text } -> DownloadFailureCause.OUT_OF_SPACE
    LINK_WAS_CUT.containsMatchIn(text) -> DownloadFailureCause.NETWORK
    REFUSAL_MARKERS.any { it in text } || REFUSED_STATUS.containsMatchIn(text) -> DownloadFailureCause.REFUSED
    NETWORK_MARKERS.any { it in text } || SERVER_ERROR.containsMatchIn(text) -> DownloadFailureCause.NETWORK
    else -> DownloadFailureCause.OTHER
}

private val OUT_OF_SPACE_MARKERS = listOf("no space left on device", "enospc", "disk full", "not enough space")

private val SERVER_ERROR = Regex("""\bhttp(?: error)? (?:5\d\d|429)\b""")

private val NETWORK_MARKERS = listOf(
    "timed out",
    "timeout",
    "connection reset",
    "connection aborted",
    "connection abort",
    "connection refused",
    "connection broken",
    "connectionpool",
    "broken pipe",
    "brokenpipe",
    "name or service not known",
    "temporary failure in name resolution",
    "unable to resolve host",
    "unknownhost",
    "failed to establish a new connection",
    "failed to connect to",
    "stream was reset",
    "closed by peer",
    "socket closed",
    "socket is closed",
    "network error",
    "no route to host",
    "network is unreachable",
    "no address associated with hostname",
    "remote end closed",
    "incomplete read",
    "incompleteread",
    "unexpected end of stream",
    "eof occurred",
    "sslerror",
    "ssl handshake",
    "too many requests",
    "no network",
)

/**
 * Phrases meaning "asking again cannot help", as the extractor words them.
 *
 * Mostly "this content is not available to you". Age-gating is here because it needs a
 * signed-in fetch the downloader cannot do, so retrying unattended will not fix it either.
 *
 * So is an ffmpeg downloader failure: our bundled ffmpeg has no network protocols by
 * design, so a format yt-dlp insists on fetching THROUGH ffmpeg — a live HLS stream — can
 * never succeed however many times it is asked. It read as transient and was re-attempted
 * on every queue change.
 */
private val PERMANENT_MARKERS = listOf(
    NO_SMALLER_COPY,
    ONLY_ITS_SOUND,
    PICTURE_STOPPED,
    "join this channel",
    "members-only",
    "private video",
    "video unavailable",
    "removed by the uploader",
    "account associated with this video has been terminated",
    "sign in to confirm your age",
    "who has paid for access",
    "not made this video available",
    "ffmpeg exited with code",
    // A server that answers an enclosure with HTML will answer with HTML again: a moved feed, a
    // paywall interstitial, a CDN error page. Without this the guard added on 2026-08-18 swapped a
    // player livelock for a download one -- QueueAutoDownloader retries a transient failure three
    // times per session with unpersisted attempts, i.e. every launch forever, while OfflineReadiness
    // counts it "waiting" and the queue banner reads "N downloading..." indefinitely.
    "which is not media",
    // The Pi's own words (ADR 110): a feed's address that leads into the home network leads there again.
    "is on the home network, so it is not fetched",
)

/**
 * The local file to play *as video*, or null.
 *
 * An audio-only download (what the queue fetches automatically) deliberately does
 * not qualify: playing it for a video request gives sound and a blank picture. Audio
 * playback uses [DownloadState.Downloaded.localPath] directly.
 */
public fun DownloadState.videoFileOrNull(): String? =
    (this as? DownloadState.Downloaded)?.takeIf { !it.audioOnly }?.localPath
