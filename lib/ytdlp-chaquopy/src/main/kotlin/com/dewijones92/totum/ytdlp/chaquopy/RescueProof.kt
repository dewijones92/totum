package com.dewijones92.totum.ytdlp.chaquopy

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.rescue.RescueSelfCheck
import com.dewijones92.totum.ytdlp.rescue.SelfCheckVerdict

/** Runs the shared [RescueSelfCheck] for the phone's cached rescue and keeps or rejects it on the verdict. */
internal object RescueProof {

    /**
     * Checks [update] if it is the rescue yt-dlp this process is really running ([activeVersion]),
     * keeping it when proven and rejecting it when it fails. Null when there was nothing to prove.
     */
    suspend fun run(
        cache: YtDlpUpdateCache,
        update: CachedUpdate,
        activeVersion: () -> String?,
        extract: suspend (HttpUrl) -> ExtractionResult,
    ): SelfCheckVerdict? {
        val url = HttpUrl.parse(RescueSelfCheck.KNOWN_VIDEO) ?: return null
        val active = activeVersion()
        if (active != update.version) {
            Diag.log(
                "engine",
                "dewidebug rescue self-check skipped without asking YouTube: this run uses " +
                    "${active ?: "the bundled yt-dlp"}, not the cached ${update.version}",
            )
            return null
        }
        val result = extract(url)
        val verdict = RescueSelfCheck.judge(result)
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
