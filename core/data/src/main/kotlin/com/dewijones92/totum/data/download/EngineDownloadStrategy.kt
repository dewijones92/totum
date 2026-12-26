package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.cause
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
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
        work.mkdirs()
        var keep = true
        try {
            val selector = selectorFor(audioOnly, maxHeight)
            Diag.log(
                "download",
                "${item.item.id.value} yt-dlp selector $selector [audioOnly=$audioOnly maxHeight=$maxHeight " +
                    "deviceBestHeight=${bestHeight() ?: "uncapped"} heldFromBefore=${work.sizeOfTree()}B]",
            )
            val request = DownloadRequest(
                url = url,
                targetDirectory = work,
                formatId = selector,
                sponsorBlockCategories = sponsorBlockCategories,
            )
            var fault: Throwable? = null
            engine.download(request).fetchedOnlyWhileAllowed(item.item.id.value, currentFetchRight()).catch { error ->
                if (error is CancellationException) throw error
                fault = error
            }.collect { event ->
                when (event) {
                    is DownloadEvent.Started -> emit(DownloadState.Downloading(0, null))
                    is DownloadEvent.Progress -> emit(progress(event))
                    is DownloadEvent.Completed -> {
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
                        val failed = DownloadState.Failed(event.reason.toString(), askAgainAtMs = event.askAgainAtMs)
                        keep = failed.cause !in CAUSES_THAT_KEEP_NOTHING
                        Diag.log(
                            "download",
                            "${item.item.id.value} yt-dlp attempt failed cause=${failed.cause} " +
                                "${if (keep) "keeping" else "dropping"} ${work.sizeOfTree()}B in ${work.name}",
                        )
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
        if (!work.exists()) return
        val size = work.sizeOfTree()
        val idleMs = clockMs() - work.newestModifiedMs()
        if (idleMs > STALE_AFTER_MS || size > MAX_KEPT_BYTES) {
            Diag.warn(
                "download",
                "${item.item.id.value} dropping ${size}B kept from an earlier attempt: untouched for " +
                    "${idleMs / MS_PER_HOUR}h (limit ${STALE_AFTER_MS / MS_PER_HOUR}h), cap ${MAX_KEPT_BYTES}B",
            )
            work.deleteRecursively()
        } else {
            Diag.log(
                "download",
                "${item.item.id.value} resuming from ${size}B kept by an earlier attempt, " +
                    "untouched for ${idleMs / MS_PER_MINUTE} min",
            )
        }
    }

    private fun faultReason(error: Throwable): String =
        "❌ The downloader hit an internal error and stopped this download (${faultSummary(error)})"
            .take(FAULT_REASON_CHARS)

    private fun progress(event: DownloadEvent.Progress): DownloadState.Downloading {
        // yt-dlp's total can lag behind bytes for estimates; drop it rather than
        // trip DownloadState's total >= downloaded invariant.
        val total = event.totalBytes?.takeIf { it >= event.bytesDownloaded }
        return DownloadState.Downloading(event.bytesDownloaded, total)
    }

    /**
     * The yt-dlp selector, preferring the wanted audio language and falling back to the plain one.
     *
     * `[language^=de]` matches `de`, `de-DE` and the dubbed variants alike, and the `/` alternative means
     * a video with no such track still downloads rather than failing -- the fallback IS the point,
     * because most videos have exactly one audio track and must be unaffected.
     */
    private fun selectorFor(audioOnly: Boolean, maxHeight: Int?): String {
        val capped = (maxHeight ?: bestHeight()).takeIf { !audioOnly }
        val codecs = if (audioOnly) "" else videoCodecsToAvoid(capped).joinToString("") { "[vcodec!^=?$it]" }

        /** Best video + best audio, merged; falls back to the best single stream. */
        val bestMerged = "bv*$codecs+ba/b"
        val base = when {
            audioOnly -> BEST_AUDIO
            capped != null -> "bv*[height<=$capped]$codecs+ba/b[height<=$capped]/$bestMerged"
            else -> bestMerged
        }
        val wanted = preferredAudioLanguages().firstOrNull()?.takeIf { it.isNotBlank() } ?: return base
        val language = wanted.substringBefore('-')
        val video = capped?.let { "bv*[height<=$it]$codecs" } ?: "bv*$codecs"
        return if (audioOnly) "ba[language^=$language]/$base" else "$video+ba[language^=$language]/$base"
    }

    public companion object {
        /** Best audio-only stream, no merge needed — small and quick. */
        private const val BEST_AUDIO = "ba/b"
        private const val MS_PER_MINUTE = 60_000L
        private const val MS_PER_HOUR = 3_600_000L
        private const val STALE_AFTER_MS = 7 * 24 * MS_PER_HOUR
        private const val MAX_KEPT_BYTES = 8L * 1024 * 1024 * 1024
        private val CAUSES_THAT_KEEP_NOTHING = setOf(DownloadFailureCause.PERMANENT, DownloadFailureCause.OUT_OF_SPACE)
        private const val FAULT_REASON_CHARS = 300
    }
}
