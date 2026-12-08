package com.dewijones92.totum.ytdlp.chaquopy

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.ExtractionResult

internal sealed interface SelfCheckVerdict {
    data class Proven(val playableFormats: Int) : SelfCheckVerdict
    data class Failed(val detail: String) : SelfCheckVerdict
    data class Inconclusive(val detail: String) : SelfCheckVerdict
}

/**
 * The proof a downloaded yt-dlp must give before it is kept: it extracts a known, stable video and
 * comes back with streams that carry a URL (which means its challenge solver ran). A network error or a
 * bot-check refusal proves nothing either way, so those leave it unproven for the next start.
 */
internal object RescueSelfCheck {

    const val KNOWN_VIDEO: String = "https://www.youtube.com/watch?v=jNQXAC9IVRw"

    fun judge(result: ExtractionResult): SelfCheckVerdict = when (result) {
        is ExtractionResult.Success -> judgeStreams(result.metadata.formats.count { it.url != null })
        is ExtractionResult.Failure.Network -> SelfCheckVerdict.Inconclusive("network: ${result.detail}")
        is ExtractionResult.Failure.UnsupportedUrl -> SelfCheckVerdict.Failed("the known video was not recognised")
        is ExtractionResult.Failure.Extractor ->
            if (result.detail.contains("not a bot", ignoreCase = true)) {
                SelfCheckVerdict.Inconclusive("bot check: ${result.detail}")
            } else {
                SelfCheckVerdict.Failed(result.detail)
            }
    }

    private fun judgeStreams(withUrl: Int): SelfCheckVerdict = when {
        withUrl > 0 -> SelfCheckVerdict.Proven(withUrl)
        else -> SelfCheckVerdict.Failed("extracted, but no stream carried a URL")
    }

    /**
     * Runs the check for [update] if it is the rescue yt-dlp this process is really running ([activeVersion]),
     * keeping it when proven and rejecting it when it fails. Null when there was nothing to prove.
     */
    suspend fun run(
        cache: YtDlpUpdateCache,
        update: CachedUpdate,
        activeVersion: () -> String?,
        extract: suspend (HttpUrl) -> ExtractionResult,
    ): SelfCheckVerdict? {
        val url = HttpUrl.parse(KNOWN_VIDEO) ?: return null
        val result = extract(url)
        val active = activeVersion()
        if (active != update.version) {
            Diag.log(
                "engine",
                "dewidebug rescue self-check skipped: this run uses ${active ?: "the bundled yt-dlp"}, " +
                    "not the cached ${update.version}",
            )
            return null
        }
        val verdict = judge(result)
        when (verdict) {
            is SelfCheckVerdict.Proven -> {
                cache.markProven(update.version)
                cache.clearRescueWanted()
                Diag.log(
                    "engine",
                    "dewidebug rescue PROVEN: yt-dlp ${update.version} (solver ${update.solverVersion ?: "bundled"}) " +
                        "extracted the known video with ${verdict.playableFormats} playable format(s); kept",
                )
            }
            is SelfCheckVerdict.Failed -> {
                cache.reject(update)
                Diag.warn(
                    "engine",
                    "dewidebug rescue FAILED its self-check: yt-dlp ${update.version} (solver " +
                        "${update.solverVersion ?: "bundled"}): ${verdict.detail}; rejected, the next start " +
                        "uses the bundled yt-dlp",
                )
            }
            is SelfCheckVerdict.Inconclusive -> Diag.log(
                "engine",
                "dewidebug rescue self-check inconclusive for yt-dlp ${update.version}: ${verdict.detail}; " +
                    "it stays unproven and is checked again next start",
            )
        }
        return verdict
    }
}
