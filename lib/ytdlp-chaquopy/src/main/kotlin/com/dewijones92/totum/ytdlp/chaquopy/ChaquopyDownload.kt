package com.dewijones92.totum.ytdlp.chaquopy

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import com.dewijones92.totum.ytdlp.bridge.parseChosen
import com.dewijones92.totum.ytdlp.bridge.parseDownloadCompletion
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import java.io.File

internal fun FaultSafeBridge.downloading(
    request: DownloadRequest,
    readyWithFfmpegAt: () -> String?,
): Flow<DownloadEvent> = channelFlow {
    val ffmpegLocation = readyWithFfmpegAt()
    trySend(DownloadEvent.Started(request.url))
    // yt-dlp calls the hook synchronously on the download thread. A plain
    // flow{} would reject emissions from there ("flow invariant violated"),
    // so the channel — safe to send to from any thread — carries them out.
    val listener = object : ProgressListener {
        override fun onChosen(facts: String) {
            trySend(parseChosen(facts))
        }

        override fun onProgress(downloadedBytes: Long, totalBytes: Long, etaSeconds: Long) {
            trySend(
                DownloadEvent.Progress(
                    bytesDownloaded = downloadedBytes,
                    totalBytes = totalBytes.takeIf { it > 0 },
                    etaSeconds = etaSeconds,
                ),
            )
        }

        override fun stopped(): Boolean = !this@channelFlow.isActive
    }
    // Named because a download's extraction is invisible otherwise: yt-dlp does its own
    // extract_info inside the download, so a report showed two ~12s extractions per
    // queued play with nothing to say the second was the downloader's.
    val video = request.url.value.takeLast(ID_CHARS)
    Diag.log("download", "extracting for download: $video")
    val resultJson = call(
        "download",
        request.url.value,
        request.targetDirectory.absolutePath,
        request.formatId,
        listener,
        ffmpegLocation,
        request.sponsorBlockCategories.joinToString(","),
    )
    if (listener.stopped()) Diag.log("download", "dewidebug yt-dlp has let go of the stopped download: $video")
    trySend(parseDownloadCompletion(request.url, resultJson) { File(it) })
}.buffer(Channel.UNLIMITED)

/** Enough of a watch URL to recognise the video in a log line. */
private const val ID_CHARS = 11

/** Called from Python (yt-dlp progress hook) via Chaquopy's Java proxying. */
public interface ProgressListener {
    /** What yt-dlp picked, as the bridge's JSON, before the first byte of it. */
    public fun onChosen(facts: String)

    public fun onProgress(downloadedBytes: Long, totalBytes: Long, etaSeconds: Long)

    public fun stopped(): Boolean
}
