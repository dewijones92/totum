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
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.Unseen
import com.dewijones92.totum.playback.EXTRA_AUDIO_ONLY
import com.dewijones92.totum.playback.EXTRA_AUDIO_URL
import com.dewijones92.totum.playback.EXTRA_SKIP_SILENCE
import com.dewijones92.totum.playback.EXTRA_VIDEO_LADDER
import com.dewijones92.totum.playback.PhoneFolders
import com.dewijones92.totum.playback.PlaybackCache
import com.dewijones92.totum.playback.SilenceCuttingAudioProcessor
import com.dewijones92.totum.playback.SilenceMode
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.captionsChosen
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastLoad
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
    silenceMode: () -> SilenceMode = { SilenceMode.DEFAULT },
    private val silences: SilencesChosen = SilencesChosen(),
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
        pictures = PhonePictureEngines(context),
    )

    val held: HeldThere =
        HeldThere(server, silences) { MadeWith(SoundSettings(boost = boostNow()), silenceMode()) }
            .also { server.firstSound = it }

    var onTvNotStarting: ((mediaId: String, step: CastStep) -> Unit)?
        get() = server.onTvNotStarting
        set(value) {
            server.onTvNotStarting = value
        }

    var onFallingBehind: ((mediaId: String) -> Unit)?
        get() = server.onFallingBehind
        set(value) {
            server.onFallingBehind = value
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

    fun leaveItsPieces(mediaId: String, tvMs: Long): Long = server.leaveItsPieces(mediaId, tvMs)

    /** What a device was sent of it at another time says nothing about what it is sent now. */
    fun startsAfresh(mediaId: String) {
        server.leaveItsPieces(mediaId, tvMs = 0)
        held.startsAfresh(mediaId)
    }

    fun stepDown(mediaId: String): CastStep? = server.stepDown(mediaId)

    fun urlFor(item: MediaItem): String? {
        val uri = item.localConfiguration?.uri?.toString() ?: return null
        held.madeHere(item.mediaId)
        return server.urlFor(item.toCastItem(uri)).also { held.opened(item.mediaId) }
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
    ): NearbyStream? {
        val uri = item.localConfiguration?.uri?.toString() ?: return null
        val castItem = item.toCastItem(uri, held.captionsFor(item.requestMetadata.extras.captionsChosen()))
        val shows = { url: String -> showsAPicture(item, castItem, url) }
        var walk: SendingWalk? = null
        val routed = publicRoute.takeUnless { onlyFromThePhone }.routedStream(
            item = castItem,
            model = model,
            boost = boostNow().name,
            audience = PublicCastAudience.NEARBY_TV,
            onPublic = { releasePhoneServing(item.mediaId, PublicCastAudience.NEARBY_TV) },
            format = format,
        ) {
            held.madeHere(item.mediaId)
            if (to == null) {
                server.urlFor(castItem, format)
            } else {
                server.walk(WantedThere(castItem, to, format, takes, shows)).also { walk = it }.url
            }
        } ?: return null
        held.opened(item.mediaId)
        val there = walk ?: return NearbyStream(routed.url, routed.direct, shows(routed.url))
        return NearbyStream(routed.url, routed.direct, there.picture) { title, startAtMs ->
            checkNotNull(there.load(title, startAtMs)) { "a way that has an address can be loaded" }
        }
    }

    /** Asks the source and may convert it, so it takes a while. */
    fun still(photo: File, title: String, control: CastControl, to: String): CastLoad? {
        val shows = { url: String -> server.sendsPicture(url) ?: true }
        return server.walk(WantedThere(Stills.itemOf(photo), to, control.format, control, shows)).load(title, 0L)
    }

    fun chooseSound(receiver: String, choice: SoundSent) = server.chooseSound(receiver, choice)

    fun boostSwitched(mediaId: String): Unit = server.boostSwitched(mediaId)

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
        held.madeAtHome(mediaId)
        held.opened(mediaId)
        tvPort.sendings(mediaId)?.apply {
            begin(mediaId)
            about(mediaId) { copy(from = ComesFrom.PI) }
            listOf(StepKind.MADE_READY, StepKind.FETCHES_PICTURE, StepKind.FETCHES_SOUND)
                .forEach { cannotSee(it, Unseen.FETCHED_ELSEWHERE, mediaId) }
        }
    }

    fun release(mediaId: String) = server.release(mediaId)

    fun clearRelayBuffers(mediaId: String? = null) = server.clearRelayBuffers(mediaId)

    fun stopAll() {
        server.stopAll()
        held.forgetAll()
        publicRoute?.endAll()
    }

    /** The item has the choice for silences of the moment it was made. What was switched since then counts more. */
    private fun MediaItem.toCastItem(uri: String, subtitleLanguage: String? = null): CastItem =
        asCastItem(uri, subtitleLanguage).let { it.copy(skipsSilence = silences.of(mediaId) ?: it.skipsSilence) }

    companion object {
        const val PORT: Int = CastStreamServer.DEFAULT_PORT
        private const val NEARBY = "the nearby device"
    }
}

private fun MediaItem.asCastItem(uri: String, subtitleLanguage: String?): CastItem {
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
        defaultSubtitleLanguage = subtitleLanguage.takeUnless { listening },
        picture = extras.picture(),
    )
}

private fun ladderIn(extras: android.os.Bundle?): List<CastRung> =
    extras?.getStringArrayList(EXTRA_VIDEO_LADDER).orEmpty().mapNotNull(CastLadderLines::decode)
