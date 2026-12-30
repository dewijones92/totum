package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.NO_SOUND_BY_ITSELF
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SongLoudness
import com.dewijones92.totum.domain.WhatCame
import com.dewijones92.totum.domain.cause
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import com.dewijones92.totum.ytdlp.SoundSelector
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.bridge.faultSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.io.IOException

/** Where a sound-only download looks for the sound. */
public enum class SoundIn { ITS_OWN_STREAM, THE_SMALLEST_FILM }

/**
 * Downloads a video through the yt-dlp engine, which fetches the separate
 * best-quality video and audio streams and merges them with the bundled ffmpeg
 * (a plain HTTP GET of one stream can't do that). Optionally cuts SponsorBlock
 * segments out of the finished file so downloads match playback.
 *
 * yt-dlp picks its own filename and container, so the download lands in a temp
 * directory and the single result is moved onto the manager's [target].
 */
public class EngineDownloadStrategy(
    private val engine: YtDlpEngine,
    private val sponsorBlockCategories: Set<String> = emptySet(),
    /**
     * Audio languages to prefer, best first — the same preference playback uses.
     *
     * It was missing entirely, so choosing German and DOWNLOADING gave you the English original, with
     * no track menu offline to correct it with. This is the PRIMARY video strategy, so the language work
     * done on the resolve path did not reach the case where it matters most: a downloaded file is the
     * one you cannot re-pick a track for.
     */
    private val preferredAudioLanguages: () -> List<String> = { emptyList() },
    private val videoCodecsToAvoid: (maxHeight: Int?) -> List<String> = { emptyList() },
    private val bestHeight: () -> Int? = { null },
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val soundIn: SoundIn = SoundIn.ITS_OWN_STREAM,
    private val songLoudness: SongLoudness = SongLoudness.Unknown,
) : DownloadStrategy {

    override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> =
        download(item, target, audioOnly, maxHeight = null)

    override fun download(
        item: PlayableItem,
        target: File,
        audioOnly: Boolean,
        maxHeight: Int?,
    ): Flow<DownloadState> = flow {
        val url = item.fetchUrl
        if (url == null) {
            emit(DownloadState.Failed("Nothing to download"))
            return@flow
        }
        val work = target.engineWorkDir()
        dropIfStale(item, work)
        val into = work.roomFor(audioOnly)
        into.mkdirs()
        var keep = true
        try {
            val deviceBest = bestHeight()
            val effectiveCap = listOfNotNull(maxHeight, deviceBest).minOrNull()?.takeIf { !audioOnly }
            val selector = selectorFor(audioOnly, effectiveCap)
            Diag.log(
                "download",
                "dewidebug ${item.item.id.value} yt-dlp selector $selector [audioOnly=$audioOnly " +
                    "maxHeight=$maxHeight deviceBestHeight=${deviceBest ?: "uncapped"} " +
                    "effectiveCap=${effectiveCap ?: "uncapped"} heldFromBefore=${work.sizeOfTree()}B]",
            )
            val request = DownloadRequest(
                url = url,
                targetDirectory = into,
                formatId = selector,
                sponsorBlockCategories = sponsorBlockCategories,
            )
            var fault: Throwable? = null
            var came: WhatCame? = null
            engine.download(request).fetchedOnlyWhileAllowed(item.item.id.value, currentFetchRight()).catch { error ->
                if (error is CancellationException) throw error
                fault = error
            }.collect { event ->
                when (event) {
                    is DownloadEvent.Started -> emit(DownloadState.Downloading(0, null))
                    is DownloadEvent.Chosen ->
                        came = WhatCame(DownloadRoute.YT_DLP, event.format, event.offered)
                    is DownloadEvent.Progress -> emit(progress(event, came))
                    is DownloadEvent.Completed -> {
                        noteLoudness(url, event)
                        val failed = putInPlace(item, event.file, target)
                        keep = failed != null && failed.cause !in CAUSES_THAT_KEEP_NOTHING
                        // Stamp the variant so a later request for the full video isn't
                        // mistaken for satisfied by an audio-only file.
                        emit(
                            failed ?: DownloadState.Downloaded(
                                target.absolutePath,
                                audioOnly = audioOnly,
                                sponsorSegmentsCut = sponsorBlockCategories.isNotEmpty(),
                            ),
                        )
                    }
                    is DownloadEvent.Failed -> {
                        val failed = event.asState(audioOnly)
                        keep = failed.cause !in CAUSES_THAT_KEEP_NOTHING
                        logFailedAttempt(item, failed, work, keep)
                        emit(failed)
                    }
                }
            }
            fault?.let { error ->
                Diag.warn(
                    "download",
                    "dewidebug ${item.item.id.value} the yt-dlp engine threw instead of reporting a failure, " +
                        "so the download is marked failed [audioOnly=$audioOnly maxHeight=$maxHeight]",
                    error,
                )
                emit(DownloadState.Failed(faultReason(error)))
            }
        } finally {
            if (!keep) work.deleteRecursively()
        }
    }.flowOn(Dispatchers.IO)

    private fun noteLoudness(url: HttpUrl, done: DownloadEvent.Completed) {
        url.youTubeVideoId()?.let { songLoudness.learned(it, done.loudness, "yt-dlp's download") }
    }

    /** A part of one film is never gone on with as another: they can have the same name. */
    private fun File.roomFor(audioOnly: Boolean): File =
        if (audioOnly && soundIn == SoundIn.THE_SMALLEST_FILM) resolve(SMALLEST_FILM) else this

    private fun logFailedAttempt(item: PlayableItem, failed: DownloadState.Failed, work: File, keep: Boolean) {
        Diag.log(
            "download",
            "${item.item.id.value} yt-dlp attempt failed cause=${failed.cause} " +
                "${if (keep) "keeping" else "dropping"} ${work.sizeOfTree()}B in ${work.name}",
        )
    }

    private fun DownloadEvent.Failed.asState(audioOnly: Boolean): DownloadState.Failed {
        val offered = noneFitted
        if (offered == null || !audioOnly || soundIn != SoundIn.ITS_OWN_STREAM) {
            return DownloadState.Failed(reason.toString(), askAgainAtMs = askAgainAtMs)
        }
        return DownloadState.Failed(
            "🎧 yt-dlp says $NO_SOUND_BY_ITSELF (it was offered ${offered.inWords()})",
            DownloadFailureCause.NO_SOUND_BY_ITSELF,
        )
    }

    private fun putInPlace(item: PlayableItem, finished: File, target: File): DownloadState.Failed? = try {
        target.delete()
        // Same filesystem (temp dir is under target's parent), so a
        // rename is instant; copy only if the platform refuses it.
        if (!finished.renameTo(target)) finished.copyTo(target, overwrite = true)
        null
    } catch (error: IOException) {
        target.delete()
        Diag.warn(
            "download",
            "dewidebug ${item.item.id.value} the finished file could not be put in its place, so the download is " +
                "marked failed [there=${finished.exists()} bytes=${finished.length()}]",
            error,
        )
        downloadFailedBy(error, "❌ The finished file could not be put in its place (${faultSummary(error)})")
    }

    private fun dropIfStale(item: PlayableItem, work: File) {
        if (!work.exists() || work.dropIfOutlived(clockMs())) return
        Diag.log(
            "download",
            "${item.item.id.value} resuming from ${work.sizeOfTree()}B kept by an earlier attempt, " +
                "untouched for ${(clockMs() - work.newestModifiedMs()) / MS_PER_MINUTE} min",
        )
    }

    private fun faultReason(error: Throwable): String =
        "❌ The downloader hit an internal error and stopped this download (${faultSummary(error)})"
            .take(FAULT_REASON_CHARS)

    private fun progress(event: DownloadEvent.Progress, came: WhatCame?): DownloadState.Downloading {
        // yt-dlp's total can lag behind bytes for estimates; drop it rather than
        // trip DownloadState's total >= downloaded invariant.
        val total = event.totalBytes?.takeIf { it >= event.bytesDownloaded }
        return DownloadState.Downloading(event.bytesDownloaded, total, came = came)
    }

    /**
     * The yt-dlp selector, preferring the wanted audio language and falling back to the plain one.
     *
     * `[language^=de]` matches `de`, `de-DE` and the dubbed variants alike, and the `/` alternative means
     * a video with no such track still downloads rather than failing -- the fallback IS the point,
     * because most videos have exactly one audio track and must be unaffected.
     */
    private fun selectorFor(audioOnly: Boolean, capped: Int?): String {
        val language = preferredAudioLanguages().firstOrNull()?.takeIf { it.isNotBlank() }?.substringBefore('-')
        if (audioOnly) return soundSelector(language)
        val codecs = videoCodecsToAvoid(capped).joinToString("") { "[vcodec!^=?$it]" }

        /** Best video + best audio, merged; falls back to the best single stream. */
        val bestMerged = "bv*$codecs+ba/b"
        val video = capped?.let { "bv*[height<=$it]$codecs" } ?: "bv*$codecs"
        val base = if (capped != null) "$video+ba/b[height<=$capped]/$bestMerged" else bestMerged
        return if (language == null) base else "$video+ba[language^=$language]/$base"
    }

    private fun soundSelector(language: String?): String = when (soundIn) {
        SoundIn.ITS_OWN_STREAM -> SoundSelector.byItself(language)
        SoundIn.THE_SMALLEST_FILM -> SoundSelector.inTheSmallestFilm(language)
    }

    public companion object {
        private const val SMALLEST_FILM = "smallest-film"
        private const val MS_PER_MINUTE = 60_000L
        private val CAUSES_THAT_KEEP_NOTHING = setOf(DownloadFailureCause.PERMANENT, DownloadFailureCause.OUT_OF_SPACE)
        private const val FAULT_REASON_CHARS = 300
    }
}
