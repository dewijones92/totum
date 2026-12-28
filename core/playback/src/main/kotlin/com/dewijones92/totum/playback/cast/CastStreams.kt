package com.dewijones92.totum.playback.cast

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.SharedGate
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.pictureOf
import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.Unseen
import com.dewijones92.totum.playback.BoostingAudioProcessor
import com.dewijones92.totum.playback.EXTRA_AUDIO_ONLY
import com.dewijones92.totum.playback.EXTRA_AUDIO_URL
import com.dewijones92.totum.playback.EXTRA_SKIP_SILENCE
import com.dewijones92.totum.playback.EXTRA_VIDEO_LADDER
import com.dewijones92.totum.playback.PhoneFolders
import com.dewijones92.totum.playback.PlaybackCache
import com.dewijones92.totum.playback.SilenceCuttingAudioProcessor
import com.dewijones92.totum.playback.SpeechGate
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.SoundSent
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import com.dewijones92.totum.playback.picture
import java.io.File

@OptIn(markerClass = [UnstableApi::class])
@Suppress("TooManyFunctions")
internal class CastStreams(
    context: Context,
    boost: () -> VolumeBoost,
    skipSilence: () -> Boolean,
    newCutter: () -> SilenceCuttingAudioProcessor,
    newBooster: () -> BoostingAudioProcessor = { BoostingAudioProcessor() },
    gate: () -> SpeechGate = { SpeechGate.OFF },
    host: CastHost,
    tvs: CastTvPort,
    refusals: CodecRefusals = CodecRefusals(),
    memory: SendingMemory = SendingMemory(),
    private val publicRoute: PublicCastRoute? = null,
) {
    private val boostNow = boost
    private val tvPort = tvs

    private val server = CastStreamServer(
        engines = { request ->
            MediaCodecAudioEngine(
                context,
                request.source,
                request.label,
                boost,
                newCutter.takeIf { request.cuts },
                newBooster,
                gate,
            )
        },
        skipSilence = skipSilence,
        host = host,
        tvs = tvs,
        tools = context.castTools(),
        upstream = PatientUpstream(
            CachedUpstream(
                factory = cachedHttpFactory(context),
                direct = directHttpFactory(context),
                heldFrom = { url, position -> PlaybackCache.heldFrom(context, url, position) },
            )::get,
        )::get,
        refusals = refusals,
        sharesFrom = PhoneFolders.sharedFrom(context),
        subtitlesFrom = PoliteSubtitles({ SharedGate.gate })::get,
        boosts = { boost() != VolumeBoost.OFF },
        memory = memory,
        atTheSource = PatientUpstream(CachedUpstream(directHttpFactory(context))::get)::get,
    )

    var onTvNotStarting: ((mediaId: String, step: CastStep) -> Unit)?
        get() = server.onTvNotStarting
        set(value) {
            server.onTvNotStarting = value
        }

    var screens: ScreenLink?
        get() = server.screens
        set(value) {
            server.screens = value
        }

    fun serveScreens(): String? = server.serveScreens()

    fun sharePicture(file: File): String? = server.sharePicture(file)

    fun shareMedia(file: File): String? = server.shareMedia(file)

    fun timelineFor(mediaId: String): CastTimeline? = server.timelineFor(mediaId)

    fun stepDown(mediaId: String): CastStep? = server.stepDown(mediaId)

    fun urlFor(item: MediaItem): String? {
        val uri = item.localConfiguration?.uri?.toString() ?: return null
        return server.urlFor(item.toCastItem(uri))
    }

    fun urlForChromecast(item: MediaItem): String? {
        val uri = item.localConfiguration?.uri?.toString() ?: return null
        return publicRoute.routedStream(
            item.toCastItem(uri),
            tvPort.current()?.screen?.model,
            boostNow().name,
            PublicCastAudience.CHROMECAST,
            onPublic = { releasePhoneServing(item.mediaId, PublicCastAudience.CHROMECAST) },
        ) { urlFor(item) }?.url
    }

    fun urlForScreen(item: MediaItem): RoutedStream? {
        val uri = item.localConfiguration?.uri?.toString() ?: return null
        return publicRoute.routedStream(
            item.toCastItem(uri),
            model = null,
            boost = boostNow().name,
            audience = PublicCastAudience.PC_BROWSER,
            onPublic = { releasePhoneServing(item.mediaId, PublicCastAudience.PC_BROWSER) },
        ) { urlFor(item) }
    }

    fun urlForNearby(
        item: MediaItem,
        model: String?,
        format: CastFormat,
        takes: TakesFiles = TakesFiles { TakesFile.As(it.type) },
        onlyFromThePhone: Boolean = false,
        to: String? = NEARBY,
        subtitleLanguage: String? = null,
    ): NearbyStream? {
        val uri = item.localConfiguration?.uri?.toString() ?: return null
        val castItem = item.toCastItem(uri, subtitleLanguage)
        val shows = { url: String -> showsAPicture(item, castItem, url) }
        var walk: SendingWalk? = null
        var original: Original.Given? = null
        val routed = publicRoute.takeUnless { onlyFromThePhone }.routedStream(
            item = castItem,
            model = model,
            boost = boostNow().name,
            audience = PublicCastAudience.NEARBY_TV,
            onPublic = { releasePhoneServing(item.mediaId, PublicCastAudience.NEARBY_TV) },
            format = format,
        ) {
            if (to == null) {
                original = server.originalFor(castItem, NEARBY, takes) as? Original.Given
                original?.url ?: server.urlFor(castItem, format)
            } else {
                server.walk(WantedThere(castItem, to, format, takes, shows)).also { walk = it }.url
            }
        } ?: return null
        val whole = original
        if (whole != null) {
            return NearbyStream(whole.url, routed.direct, whole.file.kind.picture) { title, startAtMs ->
                whole.orPacked(title, startAtMs) { atMs ->
                    server.urlFor(castItem, format)?.let { url ->
                        CastLoad(url, CastFormat.mimeOf(url, format), title, atMs, shows(url))
                    }
                }
            }
        }
        val there = walk ?: return NearbyStream(routed.url, routed.direct, shows(routed.url))
        return NearbyStream(routed.url, routed.direct, there.picture) { title, startAtMs ->
            checkNotNull(there.load(title, startAtMs)) { "a way that has an address can be loaded" }
        }
    }

    /** For a Totum TV, which has its own two ways and does not walk the ladder: the original, then once the pieces. */
    private fun Original.Given.orPacked(
        title: String,
        startAtMs: Long,
        packed: (atMs: Long) -> CastLoad?,
    ): CastLoad = CastLoad(
        url,
        type,
        title,
        startAtMs,
        file.kind.picture,
        file,
        ifRefused = { atMs ->
            packed(atMs)?.let { NextWay.Go(it) }
                ?: NextWay.Over(WhyItFailed("no way of sending it was played", reason = Reason.EVERY_WAY_WAS_REFUSED))
        },
    )

    fun chooseSound(receiver: String, choice: SoundSent) = server.chooseSound(receiver, choice)

    fun refusedThere(mediaId: String): String? = server.refusedThere(mediaId)

    fun sourceTrouble(mediaId: String): WhyItFailed? = server.sourceTrouble(mediaId)

    private fun showsAPicture(item: MediaItem, castItem: CastItem, url: String): Boolean {
        val isVideo = item.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_VIDEO
        val meantToBeWatched = !castItem.listening && when (item.requestMetadata.extras.picture()) {
            Picture.YES -> true
            Picture.NO -> false
            Picture.UNKNOWN -> isVideo || pictureOf(item.mediaId, castItem.uri) == Picture.YES
        }
        return server.sendsPicture(url) ?: meantToBeWatched
    }

    private fun releasePhoneServing(mediaId: String, audience: PublicCastAudience) {
        Diag.log(
            "cast-out",
            "dewidebug $mediaId: the ${audience.name} audience takes the home server's route, so the phone's own " +
                "serving of it (and its silence timeline) is released",
        )
        server.release(mediaId)
        tvPort.sendings(mediaId)?.apply {
            begin(mediaId)
            about(mediaId) { copy(from = ComesFrom.PI) }
            listOf(StepKind.MADE_READY, StepKind.FETCHES_PICTURE, StepKind.FETCHES_SOUND)
                .forEach { cannotSee(it, Unseen.FETCHED_ELSEWHERE, mediaId) }
        }
    }

    fun stopAll() {
        server.stopAll()
        publicRoute?.endAll()
    }

    companion object {
        const val PORT: Int = CastStreamServer.DEFAULT_PORT
        private const val NEARBY = "the nearby device"
    }
}

private fun MediaItem.toCastItem(uri: String, subtitleLanguage: String? = null): CastItem {
    val extras = requestMetadata.extras
    val listening = extras?.getBoolean(EXTRA_AUDIO_ONLY) == true
    return CastItem(
        mediaId = mediaId,
        uri = uri,
        separateAudioUrl = extras?.getString(EXTRA_AUDIO_URL),
        listening = listening,
        skipsSilence = extras?.takeIf { it.containsKey(EXTRA_SKIP_SILENCE) }?.getBoolean(EXTRA_SKIP_SILENCE),
        ladder = if (listening) emptyList() else ladderIn(extras),
        durationMs = mediaMetadata.durationMs,
        subtitles = localConfiguration?.subtitleConfigurations.orEmpty()
            .filter { TvSubtitles.carries(it.mimeType) }
            .map { CastSubtitleSource(it.uri.toString(), it.language, it.label?.toString()) },
        defaultSubtitleLanguage = subtitleLanguage,
        picture = extras.picture(),
    )
}

private fun ladderIn(extras: android.os.Bundle?): List<CastRung> =
    extras?.getStringArrayList(EXTRA_VIDEO_LADDER).orEmpty().mapNotNull(CastLadderLines::decode)
