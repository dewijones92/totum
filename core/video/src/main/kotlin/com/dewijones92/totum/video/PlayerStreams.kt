package com.dewijones92.totum.video

import com.dewijones92.totum.common.AudioTrackTag
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.audioLanguagePreference
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.PictureRung
import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.innertube.browse.InnerTubeClient
import com.dewijones92.totum.innertube.browse.InnerTubeResponse
import com.dewijones92.totum.innertube.browse.parsed
import com.dewijones92.totum.innertube.player.LiveCheck
import com.dewijones92.totum.innertube.player.NetworkUnreachable
import com.dewijones92.totum.innertube.player.PlayableFormat
import com.dewijones92.totum.innertube.player.PlayerClient
import com.dewijones92.totum.innertube.player.PlayerResponseParser
import com.dewijones92.totum.innertube.player.PlayerResult
import com.dewijones92.totum.innertube.player.StreamingData
import com.dewijones92.totum.innertube.player.audioTag

/**
 * A second opinion on what a video can stream, asked of YouTube directly.
 *
 * yt-dlp has deprecated extraction without a JavaScript runtime, and Chaquopy has no way to
 * give it one — so on Android it silently loses formats. Measured 2026-07-30 on a
 * made-for-kids video: yt-dlp on this device offers ONE format at 360p, while the same
 * video asked of `/player` as the ANDROID client offers 32 with working URLs up to 1080p.
 * With `--js-runtimes node` on a laptop yt-dlp gets the full ladder too, which is what
 * proved the runtime — not YouTube, and not SABR — was the thing missing.
 *
 * A FALLBACK, deliberately, and it was briefly the primary path. On the emulator it answered in
 * ~0.2s against extraction's 23.4s, which looked like a free win; on Dewi's actual phone the same
 * change measured 15-37 SECONDS per resolve and broke playback outright (report 0.1.312, 7 errors
 * and 17 stalls). The emulator's URLs carried no `n` and the phone's all do, so every resolve
 * there paid for a QuickJS solve. Reverted — see `VideoResolver.extractAndCache`.
 *
 * This comment used to say the URLs need no deciphering. That was true when written and is not
 * now — 140 of 140 formats on one video carry an obfuscated `n` — so a solver is supplied and
 * the response is only offered once its URLs are actually fetchable.
 */
fun interface PlayerStreams {
    /**
     * Null when YouTube refuses or the call fails; the caller falls back to yt-dlp.
     *
     * The whole response, not just its streams: [PlayerResult.Success.details] and its
     * subtitles are what let this resolve a video on its own rather than only supplement an
     * extraction that has already been paid for.
     */
    suspend fun playerFor(videoId: String): PlayerResult.Success?

    /**
     * The response to build a SABR session from. Defaults to [playerFor]; the real implementation asks the
     * EMBEDDED player first, because its endpoint is the one that is not capped at ~1MB (measured
     * 2026-09-06 — docs/todos/sabr-stops-at-one-megabyte.md).
     */
    suspend fun playerForSabr(videoId: String): PlayerResult.Success? = playerFor(videoId)

    suspend fun signedInFor(videoId: String, describe: Boolean): PlayerResult.Success? = null

    suspend fun liveCheck(videoId: String): LiveCheck = LiveCheck.Unknown("this player cannot check for a live start")

    suspend fun lengthCheck(videoId: String): LengthCheck = LengthCheck.Unknown("this player cannot check a length")
}

/** [PlayerStreams] over our own InnerTube client. */
@Suppress("TooManyFunctions")
class InnerTubePlayerStreams(
    private val innerTube: InnerTubeClient,
    /**
     * The signed-in account, asked only when the anonymous call is refused.
     *
     * Age-restricted videos are the case: report 0.1.289 had three failing with "Sign in to
     * confirm your age… rated 15". yt-dlp has no credentials, but this app holds a YouTube
     * account already, and YouTube serves a rated video to a signed-in adult.
     *
     * Null disables the fallback, which is what tests and a signed-out app want.
     */
    private val account: AccountPlayer? = null,
    /**
     * Makes the anonymous response's URLs fetchable, by solving their `n` parameter.
     *
     * Required, not decorative: every URL this client returns now carries an obfuscated `n` and
     * 403s until it is transformed — measured 2026-08-02, 140 of 140 formats on one video and 36
     * of 36 on another. The comment above once claimed these URLs needed no deciphering, which
     * was true when it was written and silently stopped being true.
     *
     * Only the ANONYMOUS response passes through here. The account path solves its own before
     * returning, and solving twice would replace an already-correct value with a transform of
     * itself — which fails in exactly the way an unsolved one does, and would be far harder to
     * spot. Null leaves URLs untouched, which is what tests and previews want.
     */
    private val solveN: (suspend (StreamingData) -> StreamingData)? = null,
    /**
     * The embedded player's answer for a video, or null when it cannot be asked (no visitor id, no host
     * flags, no timestamp). Tried first for SABR only — its formats carry no direct URLs, so it must not
     * displace the ANDROID response that progressive playback and downloads still need.
     */
    private val embedded: (suspend (String) -> PlayerResult?)? = null,
    /**
     * Whether to ask the ACCOUNT first rather than only as a rescue.
     *
     * The account path is a signed-in **TV** client, which is exactly what SmartTube is — and SmartTube
     * plays these videos in full from the same broadband on which this app cannot. Dewi, 2026-08-18:
     * *"they work great in smarttube"*. So the configuration that works is not a mystery to be
     * discovered; it is one we already implement and never reach.
     *
     * Never reached because the rescue only fired when the anonymous call was **refused**, and it is
     * not: it succeeds, hands back formats, and YouTube's SABR-only experiment then strips the video
     * URLs from them. A success that is useless does not look like a failure to a gate written for
     * failures — the fourth instance of that shape found today, and the one that matters most.
     *
     * Defaulted false so nothing changes for a signed-out app, previews, or existing tests.
     */
    private val preferAccount: () -> Boolean = { false },
    private val now: () -> Long = System::currentTimeMillis,
    private val botBackOff: com.dewijones92.totum.common.BotBackOff? = null,
    private val live: LiveStreamManifest? = null,
    private val liveStates: LiveStates? = null,
) : PlayerStreams {

    private val accountMisses = java.util.concurrent.ConcurrentHashMap<String, Long>()

    override suspend fun signedInFor(videoId: String, describe: Boolean): PlayerResult.Success? {
        val asked = preferAccount() && account != null && !askedTheAccountMomentsAgo(videoId, log = false)
        val answer = signedInFirst(videoId, describe)
        accountMisses.entries.removeIf { now() - it.value > ACCOUNT_MISS_MEMORY_MS }
        if (answer == null && asked) accountMisses[videoId] = now() else accountMisses.remove(videoId)
        return answer
    }

    private fun askedTheAccountMomentsAgo(videoId: String, log: Boolean = true): Boolean {
        val at = accountMisses[videoId] ?: return false
        if (now() - at > ACCOUNT_MISS_MEMORY_MS) return false
        if (log) Diag.log("resolve", "$videoId: the account gave nothing ${now() - at}ms ago; not asking it again")
        return true
    }

    /** What the signed-in retry needs: a token, and the timestamp streams are signed against. */
    fun interface AccountPlayer {
        suspend fun playerFor(videoId: String, describe: Boolean): PlayerResult?
    }

    override suspend fun playerForSabr(videoId: String): PlayerResult.Success? {
        embeddedFirst(videoId)?.let { return it }
        return playerFor(videoId)
    }

    /**
     * The embedded player, when it can be asked and answers with a SABR endpoint. Every way it can fail
     * to is logged with its reason, because the difference between "capped at 1MB" and "streams for an
     * hour" will otherwise be invisible in a report.
     */
    private suspend fun embeddedFirst(videoId: String): PlayerResult.Success? {
        val ask = embedded ?: return null
        val outcome = runCatching { ask(videoId) }.getOrElse { failure ->
            Diag.warn("resolve", "$videoId: the embedded player could not be asked", failure)
            null
        }
        val success = outcome.embeddedSuccess(videoId) ?: return null
        val playable = success.copy(client = PlayerClient.EMBEDDED).playable()
        return when {
            playable == null -> null
            playable.streaming.serverAbrStreamingUrl == null -> {
                Diag.log("resolve", "$videoId: the embedded player offered no SABR endpoint; falling back to ANDROID")
                null
            }
            else -> {
                Diag.log("resolve", "$videoId resolved as the EMBEDDED player — the SABR endpoint that is not capped")
                playable
            }
        }
    }

    /** The embedded answer as a success, or null with its reason logged — every reason, so a report can say why. */
    private fun PlayerResult?.embeddedSuccess(videoId: String): PlayerResult.Success? = when (this) {
        null -> {
            Diag.log("resolve", "$videoId: the embedded player was not asked (no visitor id, host flags or timestamp)")
            null
        }
        is PlayerResult.Success -> this
        is PlayerResult.Unplayable -> {
            Diag.log("resolve", "$videoId: the embedded player refused: $reason; falling back to ANDROID")
            null
        }
        is PlayerResult.Failure -> {
            Diag.warn("resolve", "$videoId: the embedded player answered unreadably: $detail")
            null
        }
    }

    override suspend fun playerFor(videoId: String): PlayerResult.Success? {
        signedInFirst(videoId, describe = true)?.let { return it }
        val anonymous = anonymousPlayer(videoId)
        (anonymous as? PlayerResult.Success)?.let { return it }
        // Only now, because the signed-in call costs a token refresh and a second round trip, and
        // the overwhelming majority of videos never need it.
        val accountAnswer = account?.takeUnless { askedTheAccountMomentsAgo(videoId) }
            ?.playerFor(videoId, describe = false)
        accountAnswer.noteIfUpcoming(videoId, "the signed-in TV client (second opinion)")
        val signedIn = accountAnswer as? PlayerResult.Success ?: return null
        Diag.log("resolve", "$videoId needed the signed-in account (refused anonymously: ${anonymous.reasonForLog()})")
        return signedIn.describedByTheRefusal(videoId, anonymous)
    }

    /**
     * The signed-in response, borrowing the anonymous refusal's metadata when it has none of its own.
     *
     * The two hold different halves of one video and neither is enough alone: the signed-in TV client
     * supplies streams and NO readable metadata, while the refusal supplies title, author and length and
     * no streams. Joining them is what makes an age-restricted video showable as well as playable.
     */
    private fun PlayerResult.Success.describedByTheRefusal(
        videoId: String,
        anonymous: PlayerResult?,
    ): PlayerResult.Success {
        val describedBy = (anonymous as? PlayerResult.Unplayable)?.details
        if (details != null || describedBy == null) return this
        Diag.log("resolve", "$videoId described by the refused anonymous response: \"${describedBy.title}\"")
        return copy(details = describedBy)
    }

    /**
     * The signed-in TV client's answer, when we should be asking it first — null otherwise.
     *
     * Falls through to anonymous rather than failing if it gives nothing, because a token can expire
     * between the check and the call.
     */
    private suspend fun signedInFirst(videoId: String, describe: Boolean): PlayerResult.Success? {
        if (!preferAccount() || account == null || askedTheAccountMomentsAgo(videoId)) return null
        // The REASON, not just "gave nothing": a line that cannot tell a refusal from an expired token
        // or a dead network makes this path undebuggable from a report.
        val outcome = account.playerFor(videoId, describe)
        outcome.noteIfUpcoming(videoId, "the signed-in TV client")
        if (outcome is PlayerResult.Failure && outcome.unreachable) {
            Diag.warn("resolve", "$videoId: the signed-in TV client could not reach YouTube (${outcome.detail})")
            throw NetworkUnreachable(outcome.detail)
        }
        val signedIn = outcome as? PlayerResult.Success
        Diag.log(
            "resolve",
            if (signedIn != null) {
                "$videoId resolved as the signed-in TV client"
            } else {
                "$videoId: the signed-in TV client gave nothing ($outcome); trying anonymously"
            },
        )
        return signedIn?.let { live?.applyTo(videoId, it) ?: it }
    }

    /**
     * The same response with fetchable URLs, or null when none survived solving.
     *
     * Null rather than a response full of URLs that will 403: the caller then falls back to
     * extraction, which is slower but works. Handing back streams that cannot be fetched would
     * turn a slow start into a broken video.
     */
    private suspend fun PlayerResult.Success.playable(): PlayerResult.Success? {
        val solve = solveN ?: return this
        val solved = copy(streaming = solve(streaming))
        // A SABR endpoint counts as fetchable. Without this the SABR-only sessions -- the ones with no
        // direct URLs at all, which is the whole reason the SABR path was built -- were discarded here
        // and `overSabr` never got to ask. See StreamingData.playableSomehow.
        if (!solved.streaming.playableSomehow) {
            Diag.log(
                "resolve",
                "the fast player response had nothing fetchable after solving n, and no SABR endpoint " +
                    "[as $client: ${streaming.whyNothingFetchable()}]",
            )
            return null
        }
        if (solved.streaming.directlyPlayable.isEmpty()) {
            Diag.log(
                "resolve",
                "nothing directly fetchable after solving n, but a SABR session is offered " +
                    "[as $client: ${streaming.whyNothingFetchable()}]",
            )
        }
        return solved
    }

    override suspend fun liveCheck(videoId: String): LiveCheck {
        val viaAccount = account?.let {
            runCatching { it.playerFor(videoId, describe = false) }.getOrElse { failure ->
                Diag.warn("live", "$videoId: the signed-in check threw", failure)
                null
            }
        }
        viaAccount.asLiveCheck(videoId, "the signed-in TV client")?.let { return it }
        val anonymous = anonymousPlayer(videoId)
        return anonymous.asLiveCheck(videoId, "the anonymous player")
            ?: LiveCheck.Unknown(
                "signed-in said ${viaAccount.reasonForLog()}; anonymous said ${anonymous.reasonForLog()}",
            )
    }

    private fun PlayerResult?.asLiveCheck(videoId: String, via: String): LiveCheck? = when (this) {
        is PlayerResult.Success -> if (isLiveNow()) LiveCheck.Live(via) else LiveCheck.Ended(via)
        is PlayerResult.Unplayable -> upcoming?.let { early ->
            noteIfUpcoming(videoId, via)
            LiveCheck.StillUpcoming(early, via)
        }
        is PlayerResult.Failure, null -> null
    }

    private fun PlayerResult.Success.isLiveNow(): Boolean =
        contentKindOf(details, streaming) == MediaContentKind.LIVE

    private fun PlayerResult?.noteIfUpcoming(videoId: String, via: String) {
        val upcoming = (this as? PlayerResult.Unplayable)?.upcoming ?: return
        liveStates?.noteUpcoming(videoId, upcoming, via)
    }

    /** The parsed anonymous response, refusals included — see [playerFor] for why they matter. */
    private suspend fun anonymousPlayer(videoId: String): PlayerResult? {
        val parsed = anonymousParsed(videoId, "second opinion")
        return if (parsed is PlayerResult.Success) {
            parsed.playable().also { botBackOff?.served("second opinion for $videoId") }
        } else {
            parsed
        }
    }

    override suspend fun lengthCheck(videoId: String): LengthCheck {
        val parsed = anonymousParsed(videoId, "length check")
        return when (parsed) {
            is PlayerResult.Success -> {
                botBackOff?.served("length check for $videoId")
                val kind = contentKindOf(parsed.details, parsed.streaming)
                val seconds = parsed.details?.lengthSeconds
                when {
                    kind == MediaContentKind.LIVE -> LengthCheck.LiveNow(VIA_ANONYMOUS)
                    seconds == null -> LengthCheck.SaysNone("the answer carried no length")
                    else -> LengthCheck.Known(seconds, kind == MediaContentKind.WAS_LIVE, VIA_ANONYMOUS)
                }
            }
            is PlayerResult.Unplayable -> parsed.asLengthCheck()
            is PlayerResult.Failure -> LengthCheck.Unknown("unreadable: ${parsed.detail}")
            null -> LengthCheck.Unknown("YouTube did not answer")
        }
    }

    private fun PlayerResult.Unplayable.asLengthCheck(): LengthCheck {
        val seconds = details?.lengthSeconds
        return when {
            upcoming != null -> LengthCheck.Upcoming(VIA_ANONYMOUS)
            seconds != null -> LengthCheck.Known(seconds, details?.isLive == true, VIA_ANONYMOUS)
            reason.contains("not a bot", ignoreCase = true) || reason.contains("backing off", ignoreCase = true) ->
                LengthCheck.Unknown(reason)
            else -> LengthCheck.SaysNone("refused: $reason")
        }
    }

    private suspend fun anonymousParsed(videoId: String, what: String): PlayerResult? {
        if (botBackOff?.allows("$what for $videoId") == false) {
            return PlayerResult.Unplayable("anonymous YouTube is backing off after a bot check")
        }
        val response = runCatching { innerTube.player(videoId) }.getOrElse { failure ->
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            Diag.warn("resolve", "$what for $videoId could not be fetched", failure)
            return null
        }
        val success = response as? InnerTubeResponse.Success ?: run {
            Diag.log("resolve", "$what for $videoId: $response")
            return null
        }
        return when (val parsed = success.parsed { PlayerResponseParser.parse(it) }) {
            is PlayerResult.Success -> parsed
            is PlayerResult.Unplayable -> {
                Diag.log("resolve", "$what for $videoId refused: ${parsed.reason}")
                parsed.noteIfUpcoming(videoId, "the anonymous player")
                if (parsed.reason.contains("not a bot", ignoreCase = true)) {
                    botBackOff?.refused("$what for $videoId")
                }
                parsed
            }
            is PlayerResult.Failure -> {
                Diag.warn("resolve", "$what for $videoId unreadable: ${parsed.detail}")
                null
            }
        }
    }
}

/**
 * The same quality ladder as [videoQualities], built from a `/player` response.
 *
 * Kept beside the yt-dlp mapping rather than merged with it: the two inputs describe formats
 * differently (a `MediaFormat` knows codecs and whether it has audio; a `PlayableFormat`
 * carries only a mime type), so a shared function would be a shared function with two
 * disjoint halves. What IS shared is [VideoQuality], which is the part that matters.
 */
@Suppress("CyclomaticComplexMethod")
internal fun StreamingData.videoQualities(
    wanted: List<String> = emptyList(),
    support: VideoCodecSupport = VideoCodecSupport.Permissive,
): List<VideoQuality> {
    liveManifestUrl?.let { live ->
        return liveRenditions(live, support).ifEmpty {
            val height = bestOfferedHeight ?: LIVE_LABEL_HEIGHT
            listOf(VideoQuality(LIVE_ID, "🔴 Live", height, live, audioUrl = null))
        }
    }
    val audio = bestAudioFormat(wanted)
    val byAudio = audioLanguagePreference(wanted)
    // The bar every height has to clear: the best sound anywhere on this video, muxed streams
    // included. Without it a muxed rung was preferred on being muxed alone, so asking for German
    // where German exists only as an audio-only track served the English muxed — report 0.1.373's
    // bug reached by the second-opinion route. See ASecondOpinionRungKeepsYourTrackTest.
    val bestSound = directlyPlayable.filter { it.carriesSound }
        .map { it.audioTag }
        .maxWithOrNull(byAudio) ?: AudioTrackTag.Unknown

    return directlyPlayable
        .filter { it.height != null && it.mimeType?.startsWith("video/") == true }
        .filter { support.canDecode(it.videoCodec, it.width, it.height) }
        .groupBy { it.height!! }
        .mapNotNull { (height, atHeight) ->
            // A muxed stream needs no merge, so prefer it — but only while its sound is what you
            // asked for; otherwise pair video with the best audio, exactly as the yt-dlp path does.
            val muxed = atHeight.filter { it.carriesSound }.bestSounding(wanted)
            val videoOnlyOrder = compareBy<PlayableFormat> { support.preference(it.videoCodec, it.width, it.height) }
                .thenByDescending { it.bitrate ?: 0 }
            val videoOnly = atHeight.filterNot { it.carriesSound }.sortedWith(videoOnlyOrder).firstOrNull()
            val best = when {
                muxed != null && byAudio.compare(muxed.audioTag, bestSound) >= 0 ->
                    muxed.url?.let { quality(height, it, null, muxed.audioTag, muxed.videoCodec, muxed.fps) }
                // Nothing at this height speaks the language you asked for and there is no
                // video-only stream to pair with the audio that does, so the height is dropped:
                // the ladder is the ladder for the track you are listening to. Offering it anyway
                // sends the auto-pick — which takes the tallest — back to the dub.
                videoOnly != null && audio != null && byAudio.compare(audio.audioTag, bestSound) >= 0 ->
                    videoOnly.url?.let {
                        quality(
                            height,
                            it,
                            audio.url,
                            audio.audioTag,
                            videoOnly.videoCodec,
                            videoOnly.fps
                        )
                    }
                else -> null
            }
            val soundRight = audio != null && byAudio.compare(audio.audioTag, bestSound) >= 0
            best?.let { found ->
                val others = if (soundRight) atHeight.alternatesTo(found, audio, videoOnlyOrder) else emptyList()
                val slower = if (soundRight) atHeight.lowerFrameRatesTo(found, audio, videoOnlyOrder) else emptyList()
                found.copy(alternates = others, lowerFrameRates = slower)
            }
        }
        .sortedByDescending { it.height }
}

private fun StreamingData.liveRenditions(manifest: HttpUrl, support: VideoCodecSupport): List<VideoQuality> {
    val order = compareBy<PlayableFormat> { support.preference(it.videoCodec, it.width, it.height) }
        .thenByDescending { it.bitrate ?: 0 }
    return directlyPlayable
        .filter { it.height != null && it.mimeType?.startsWith("video/") == true }
        .filter { support.canDecode(it.videoCodec, it.width, it.height) }
        .groupBy { it.height!! }
        .map { (height, atHeight) ->
            val perFrameRate = atHeight.groupBy { it.fps }
                .toSortedMap(compareByDescending { it ?: 0 })
                .values
                .map { sameRate -> liveRendition(manifest, height, sameRate.sortedWith(order).first()) }
            perFrameRate.first().copy(lowerFrameRates = perFrameRate.drop(1))
        }
        .sortedByDescending { it.height }
}

private fun liveRendition(manifest: HttpUrl, height: Int, format: PlayableFormat): VideoQuality {
    val rung = PictureRung(height, format.fps?.takeIf { it > 0 })
    return VideoQuality(
        id = "$height",
        label = "🔴 ${rung.text}",
        height = height,
        videoUrl = manifest,
        audioUrl = null,
        fps = rung.fps,
        fromManifest = true,
        manifestCodec = format.videoCodec,
    )
}

/** Whether this format carries audio at all: an audio-only track, or a muxed stream. */
internal val PlayableFormat.videoCodec: String?
    get() = CODECS.find(mimeType.orEmpty())?.groupValues?.get(1)?.substringBefore(',')?.trim()

private val CODECS = Regex("""codecs="([^"]+)"""")

private val PlayableFormat.carriesSound: Boolean
    get() = mimeType?.startsWith("audio/") == true || mimeType?.contains("mp4a") == true

private const val LIVE_ID = "live"
private const val LIVE_LABEL_HEIGHT = 1080

private fun quality(
    height: Int,
    url: HttpUrl,
    audioUrl: HttpUrl?,
    audio: AudioTrackTag,
    codec: String?,
    fps: Int? = null,
) = VideoQuality(
    "$height",
    QualityLabel.of(height, codec).text,
    height,
    url,
    audioUrl,
    codec = codec,
    audio = audio,
    fps = fps,
)

private fun List<PlayableFormat>.lowerFrameRatesTo(
    primary: VideoQuality,
    audio: PlayableFormat?,
    order: Comparator<PlayableFormat>,
): List<VideoQuality> {
    val top = primary.fps ?: return emptyList()
    audio ?: return emptyList()
    return filterNot { it.carriesSound }
        .filter { (it.fps ?: top) < top }
        .groupBy { it.fps!! }
        .toSortedMap(compareByDescending { it })
        .values
        .mapNotNull { sameRate -> sameRate.sortedWith(order).firstOrNull() }
        .mapNotNull { other ->
            other.url?.let { quality(primary.height, it, audio.url, audio.audioTag, other.videoCodec, other.fps) }
        }
}

private fun List<PlayableFormat>.alternatesTo(
    primary: VideoQuality,
    audio: PlayableFormat?,
    order: Comparator<PlayableFormat>,
): List<VideoQuality> {
    audio ?: return emptyList()
    val family = VideoCodecFamily.of(primary.codec)
    return filterNot { it.carriesSound }
        .filter { VideoCodecFamily.of(it.videoCodec) != family }
        .groupBy { VideoCodecFamily.of(it.videoCodec) }.values
        .mapNotNull { sameCodec -> sameCodec.sortedWith(order).firstOrNull() }
        .mapNotNull { other ->
            other.url?.let { quality(primary.height, it, audio.url, audio.audioTag, other.videoCodec, other.fps) }
        }
}

/** Best audio-only stream, for "Listen" mode and as the merge partner for a video-only one. */
internal fun StreamingData.bestAudioUrl(wanted: List<String> = emptyList()): HttpUrl? = liveManifestUrl
    ?: bestAudioFormat(wanted)?.url

private fun StreamingData.bestAudioFormat(wanted: List<String>): PlayableFormat? =
    directlyPlayable.filter { it.mimeType?.startsWith("audio/") == true }.bestSounding(wanted)

/**
 * The best single stream that carries picture AND sound, or null when every format is split.
 *
 * The default the app plays, matching what the yt-dlp path picks: one stream is reliable and
 * data-friendly, and the quality menu offers the higher merged ladders on demand. Choosing the
 * tallest format here instead would quietly make every play a merged 2160p one.
 */
internal fun StreamingData.bestMuxedUrl(wanted: List<String> = emptyList()): HttpUrl? = liveManifestUrl
    ?: directlyPlayable
        .filter { it.mimeType?.startsWith("video/") == true && it.mimeType?.contains("mp4a") == true }
        .bestSounding(wanted, tieBreak = compareBy { it.height ?: 0 })
        ?.url

/** Language first, then [tieBreak] — the same rule the yt-dlp path uses. */
private fun List<PlayableFormat>.bestSounding(
    wanted: List<String>,
    tieBreak: Comparator<PlayableFormat> = compareBy { it.bitrate ?: 0 },
): PlayableFormat? = filter { it.url != null }.maxWithOrNull(
    compareBy(audioLanguagePreference(wanted)) { format: PlayableFormat -> format.audioTag }.then(tieBreak),
)

private fun PlayerResult?.reasonForLog(): String = when (this) {
    is PlayerResult.Unplayable -> reason
    is PlayerResult.Failure -> detail
    is PlayerResult.Success -> "answered, but nothing playable"
    null -> "no answer"
}

private const val ACCOUNT_MISS_MEMORY_MS = 20_000L
private const val VIA_ANONYMOUS = "the anonymous player"
