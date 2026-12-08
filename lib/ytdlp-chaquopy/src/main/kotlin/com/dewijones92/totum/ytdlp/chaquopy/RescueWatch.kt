package com.dewijones92.totum.ytdlp.chaquopy

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.ExtractionResult

/** Which extraction errors say the yt-dlp itself is broken, rather than the video or the network. */
internal object RescueSignals {

    private val engineFaults = listOf(
        "requested format is not available",
        "challenge solver",
        "unable to extract",
        "nsig extraction failed",
    )

    fun isEngineFault(detail: String): Boolean = engineFaults.any { detail.contains(it, ignoreCase = true) }
}

/**
 * Counts consecutive engine-fault failures on DISTINCT videos. One video failing says nothing about
 * yt-dlp (it may be removed or restricted); several different ones in a row with no success between
 * is what a broken extractor looks like.
 */
internal class RescueTrigger(private val distinctVideosNeeded: Int = DEFAULT_DISTINCT_VIDEOS) {

    private val failed = LinkedHashSet<String>()

    @Synchronized
    fun succeeded() = failed.clear()

    /** True exactly when this failure is the one that reaches the threshold. */
    @Synchronized
    fun failed(videoId: String): Boolean = failed.add(videoId) && failed.size == distinctVideosNeeded

    @Synchronized
    fun videos(): List<String> = failed.toList()

    companion object {
        const val DEFAULT_DISTINCT_VIDEOS = 3
    }
}

/**
 * Watches the extractions the app really makes. When the bundled yt-dlp is failing on YouTube it
 * records that a rescue is wanted and asks the updater to fetch one; when extractions succeed
 * again with no rescue in use, it withdraws the request.
 */
internal class RescueWatch(
    private val cache: YtDlpUpdateCache,
    private val bundled: BundledPair,
    private val onWanted: () -> Unit,
    private val trigger: RescueTrigger = RescueTrigger(),
) {

    fun observe(url: HttpUrl, result: ExtractionResult, rescueInUse: String?) {
        when {
            result is ExtractionResult.Success && result.metadata.formats.isNotEmpty() -> succeeded(rescueInUse)
            result is ExtractionResult.Failure.Extractor && RescueSignals.isEngineFault(result.detail) ->
                failed(videoId(url), result.detail, rescueInUse)
        }
    }

    private fun succeeded(rescueInUse: String?) {
        val had = trigger.videos()
        trigger.succeeded()
        if (rescueInUse == null && cache.rescueWanted() != null) {
            cache.clearRescueWanted()
            Diag.log(
                "engine",
                "dewidebug rescue withdrawn: the bundled yt-dlp ${bundled.ytDlp} extracted a video again " +
                    "(failures seen before: $had)",
            )
        }
    }

    private fun failed(id: String, detail: String, rescueInUse: String?) {
        val tripped = trigger.failed(id)
        val seen = trigger.videos()
        Diag.log(
            "engine",
            "dewidebug extraction failed like a broken yt-dlp on $id (${seen.size} distinct video(s) in a row: " +
                "$seen; bundled=${bundled.ytDlp} rescueInUse=${rescueInUse ?: "none"}): ${detail.take(DETAIL_CHARS)}",
        )
        if (!tripped) return
        val reason = "extraction failed on ${seen.size} distinct videos in a row $seen with no success between; " +
            "bundled yt-dlp ${bundled.ytDlp}, rescue in use ${rescueInUse ?: "none"}; " +
            "last: ${detail.take(DETAIL_CHARS)}"
        val isNew = cache.wantRescue(reason)
        Diag.warn(
            "engine",
            "dewidebug rescue wanted (${if (isNew) "new request" else "already requested"}): $reason",
        )
        onWanted()
    }

    private fun videoId(url: HttpUrl): String =
        Regex("""[?&]v=([\w-]{11})""").find(url.value)?.groupValues?.get(1) ?: url.value

    private companion object {
        const val DETAIL_CHARS = 200
    }
}
