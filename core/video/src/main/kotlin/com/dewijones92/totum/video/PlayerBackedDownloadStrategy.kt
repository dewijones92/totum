package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.YoungStreamUrl
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.download.KeptStreams
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.StoppedAt
import com.dewijones92.totum.domain.cause
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.io.File

/**
 * Downloads a video the way the app PLAYS it — through its own signed-in resolution.
 *
 * The path exists because of an asymmetry Dewi hit on 2026-08-06: YouTube serves members-only
 * videos to the signed-in app and refuses them to yt-dlp, which has no account (it removed OAuth
 * login, and the app holds TV device-code tokens for InnerTube, which is a different mechanism).
 * So three Novara episodes in his queue could be played and never downloaded.
 *
 * It resolves through the SAME [VideoResolver] playback uses — so whatever reaches a video for
 * playing reaches it for downloading, with no second idea of how to get at a stream — and then
 * copies the audio. Two kinds of URL come back and both are handled:
 *
 *  - a **`sabr://`** URL, which is how an authenticated stream is fetched at all: a plain ranged GET
 *    of an ANDROID-client URL serves its first megabyte and then 403s forever (measured 2026-07-31).
 *  - an ordinary **https** URL, for everything else.
 *
 * Audio only, deliberately. It is what the queue's automatic fetch wants, it needs no muxing, and
 * the full-video case already works through yt-dlp for every video that is not gated.
 */
class PlayerBackedDownloadStrategy(
    /** The audio URL for a watch URL, resolved exactly as playback resolves it. */
    private val resolveAudioUrl: suspend (PlayableItem) -> HttpUrl?,
    /** Plain-HTTP fetch, so an ordinary URL is not downloaded twice in two ways. */
    private val http: DownloadStrategy,
    private val resolveVideo: suspend (PlayableItem, Int?) -> VideoQuality? = { _, _ -> null },
    private val fetch: RangedFetch? = null,
    private val merge: suspend (File, File, File) -> String? = { _, _, _ -> "no merger" },
    private val sabr: SabrRoute = SabrRoute.NONE,
    private val forgetAddress: (PlayableItem) -> Unit = {},
) : DownloadStrategy {

    override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> =
        download(item, target, audioOnly, maxHeight = null)

    override fun download(
        item: PlayableItem,
        target: File,
        audioOnly: Boolean,
        maxHeight: Int?,
    ): Flow<DownloadState> = flow {
        if (item.handle !is PlayHandle.Video) {
            emit(DownloadState.Failed("only a video can be fetched through the player"))
            return@flow
        }
        val ending = if (audioOnly) Ending.FetchItsSound(null) else bothStreams(item, target, maxHeight) { emit(it) }
        if (ending !is Ending.FetchItsSound) return@flow
        val stoppedAt = ending.pictureStoppedAt
        emitAll(
            itsSound(item, target).map { state ->
                if (state !is DownloadState.Downloaded) return@map state
                KeptStreams(target).run { if (stoppedAt == null) drop() else countAfresh() }
                state.copy(pictureStoppedAt = stoppedAt)
            },
        )
    }.flowOn(Dispatchers.IO)

    private fun itsSound(item: PlayableItem, target: File): Flow<DownloadState> = flow {
        val url = resolveAudioUrl(item)
        if (url == null) {
            // Named, because "the signed-in path also failed" and "the signed-in path never ran"
            // are different problems and this is the only place that can tell them apart.
            emit(DownloadState.Failed("the signed-in path could not resolve an audio stream either"))
            return@flow
        }
        // ASKED, never sniffed. A SABR URL is not a scheme — it is the real endpoint with this
        // app's markers appended (`__totum_video=`, `__totum_itag=`), so a `startsWith("sabr://")`
        // test says no to every real one. That mistake sent gated videos down the plain-HTTP path,
        // which fetched the SABR endpoint with a GET and wrote the 2KB refusal as a "download":
        // a file that existed, played nothing, and reported success. Caught by the instrumented
        // test on 2026-08-06. One call decides, the same one playback uses.
        val sabrBytes = sabr.bytes(url, item, target)
        val ranged = fetch
        if (sabrBytes == null && ranged != null) {
            emitAll(rangedSound(ranged, url, item, target))
            return@flow
        }
        if (sabrBytes == null) {
            Diag.log("download", "fetching \"${item.item.title}\" from its resolved audio URL")
            http.download(item.item.copy(mediaUrl = url).let { PlayableItem(it, PlayHandle.Podcast()) }, target, true)
                .collect { emit(if (it is DownloadState.Downloaded) it.copy(audioOnly = true) else it) }
            return@flow
        }
        emitAll(sabrBytes)
    }

    private suspend fun bothStreams(
        item: PlayableItem,
        target: File,
        maxHeight: Int?,
        emit: suspend (DownloadState) -> Unit,
    ): Ending {
        val title = item.item.title
        val fetch = fetch ?: return Ending.FetchItsSound(null)
        var quality = pictureOf(item, maxHeight) ?: return itsSoundFor(target)
        val streams = PictureAndSound(fetch, merge)
        var ending = streams.into(target, title, quality, maxHeight, emit)
        while (ending == Ending.AskForAFreshAddress) {
            quality = freshPictureOf(item, maxHeight) ?: return itsSoundFor(target)
            ending = streams.into(target, title, quality, maxHeight, emit)
        }
        when (ending) {
            Ending.Whole -> {
                Diag.log("download", "\"$title\" downloaded as ${quality.label} video + audio (${target.length()}B)")
                emit(DownloadState.Downloaded(target.absolutePath, audioOnly = false))
            }
            is Ending.TryAgain ->
                emit(ending.failed.copy(reason = "the signed-in video fetch stopped: ${ending.failed.reason}"))
            is Ending.ItsSound -> emit(
                DownloadState.Downloaded(
                    target.absolutePath,
                    audioOnly = true,
                    pictureStoppedAt = ending.pictureStoppedAt,
                ),
            )
            is Ending.FetchItsSound, Ending.AskForAFreshAddress -> Unit
        }
        return ending
    }

    private fun itsSoundFor(target: File): Ending {
        val picture = KeptStreams(target).picture
        val percent = picture.percent().takeIf { picture.bytes > 0 }
        return Ending.FetchItsSound(percent?.let { StoppedAt(it, refused = true) })
    }

    private suspend fun pictureOf(item: PlayableItem, maxHeight: Int?): VideoQuality? {
        val quality = resolveVideo(item, maxHeight)
        if (quality == null) {
            Diag.log(
                "download",
                "\"${item.item.title}\": the signed-in path gave no video stream; fetching the sound only",
            )
        }
        return quality
    }

    private suspend fun freshPictureOf(item: PlayableItem, maxHeight: Int?): VideoQuality? {
        forgetAddress(item)
        val quality = pictureOf(item, maxHeight) ?: return null
        val wait = YoungStreamUrl.retryDelayMs(quality.videoUrl.value, System.currentTimeMillis(), errorCount = 1)
        Diag.log(
            "download",
            "dewidebug \"${item.item.title}\": a fresh address as ${quality.label}, young wait ${wait ?: 0}ms",
        )
        wait?.let { delay(it) }
        return quality
    }

    private fun rangedSound(ranged: RangedFetch, url: HttpUrl, item: PlayableItem, target: File): Flow<DownloadState> =
        flow {
            val expected = RangedFetch.lengthOf(url)
            Diag.log(
                "download",
                "fetching \"${item.item.title}\" from its resolved audio URL in ranges (${expected ?: -1}B expected)",
            )
            val started = System.nanoTime()
            emit(DownloadState.Downloading(0, expected))
            val failed = ranged.fetch(url, target) { emit(DownloadState.Downloading(it, expected)) }
            val seconds = (System.nanoTime() - started) / NANOS_PER_SECOND.toDouble()
            if (failed != null) {
                target.delete()
                Diag.warn(
                    "download",
                    "\"${item.item.title}\": the ranged fetch failed after ${"%.1f".format(seconds)}s " +
                        "(cause=${failed.cause}: ${failed.reason})",
                )
                emit(failed.copy(reason = "the signed-in audio fetch failed: ${failed.reason}"))
                return@flow
            }
            val bytes = target.length()
            Diag.log(
                "download",
                "\"${item.item.title}\" sound fetched in ranges: ${bytes}B in ${"%.1f".format(seconds)}s " +
                    "(${(bytes / BYTES_PER_KB / seconds.coerceAtLeast(MIN_SECONDS)).toLong()} KB/s)",
            )
            emit(DownloadState.Downloaded(target.absolutePath, audioOnly = true))
        }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val BYTES_PER_KB = 1024.0
        const val MIN_SECONDS = 0.001
    }
}
