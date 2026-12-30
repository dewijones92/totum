package com.dewijones92.totum.ytdlp

import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.OfferedFormats
import com.dewijones92.totum.common.StatedLoudness
import java.io.File

/** What to download and where to put it. */
public data class DownloadRequest(
    val url: HttpUrl,
    val targetDirectory: File,
    /**
     * A yt-dlp format selector (e.g. a [MediaFormat.formatId], or `"bv*+ba/b"`
     * for best video+audio merged). null lets yt-dlp choose the best. A
     * selector that merges two streams needs the engine's bundled ffmpeg.
     */
    val formatId: String? = null,
    /**
     * SponsorBlock categories to cut out of the finished file (needs ffmpeg to
     * remux), e.g. `"sponsor"`, `"selfpromo"`. Empty means keep the whole file.
     * A generic passthrough to yt-dlp's `--sponsorblock-remove`; the caller
     * owns the category policy.
     */
    val sponsorBlockCategories: Set<String> = emptySet(),
)

/**
 * Events emitted while a download runs. [Completed] and [Failed] are
 * terminal; nothing is emitted after them.
 */
public sealed interface DownloadEvent {

    public data class Started(val url: HttpUrl) : DownloadEvent

    /**
     * What yt-dlp picked, told before the first byte of it. A film made of two files is told once for each.
     */
    public data class Chosen(val format: FetchedFormat, val offered: OfferedFormats? = null) : DownloadEvent

    public data class Progress(
        val bytesDownloaded: Long,
        val totalBytes: Long?,
        val etaSeconds: Long?,
    ) : DownloadEvent {
        init {
            require(bytesDownloaded >= 0) { "bytesDownloaded must not be negative" }
            require(totalBytes == null || totalBytes >= bytesDownloaded) {
                "totalBytes must be at least bytesDownloaded when known"
            }
        }

        /** 0.0–1.0 when the total size is known, else null. */
        public val fraction: Double?
            get() = totalBytes?.takeIf { it > 0 }?.let { bytesDownloaded.toDouble() / it }
    }

    public data class Completed(
        val file: File,
        val loudness: List<StatedLoudness> = emptyList(),
    ) : DownloadEvent

    public data class Failed(
        val reason: ExtractionResult.Failure,
        val askAgainAtMs: Long? = null,
        /** What there was to choose from, told only when nothing of it was what the selector asked for. */
        val noneFitted: OfferedFormats? = null,
    ) : DownloadEvent
}
