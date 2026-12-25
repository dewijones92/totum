package com.dewijones92.totum.ytdlp.rescue

import com.dewijones92.totum.common.toldToWait
import com.dewijones92.totum.ytdlp.ExtractionResult

public sealed interface SelfCheckVerdict {
    public data class Proven(val playableFormats: Int) : SelfCheckVerdict
    public data class Failed(val detail: String) : SelfCheckVerdict
    public data class Inconclusive(val detail: String) : SelfCheckVerdict
}

/**
 * The proof a downloaded yt-dlp must give before it is kept: it extracts a known, stable video and
 * comes back with streams that carry a URL (which means its challenge solver ran). A network error or a
 * bot-check refusal proves nothing either way, so those leave it unproven for the next start.
 */
public object RescueSelfCheck {

    public const val KNOWN_VIDEO: String = "https://www.youtube.com/watch?v=jNQXAC9IVRw"

    public fun judge(result: ExtractionResult): SelfCheckVerdict = when (result) {
        is ExtractionResult.Success -> judgeStreams(result.metadata.formats.count { it.url != null })
        is ExtractionResult.Failure.Network -> SelfCheckVerdict.Inconclusive("network: ${result.detail}")
        is ExtractionResult.Failure.UnsupportedUrl -> SelfCheckVerdict.Failed("the known video was not recognised")
        is ExtractionResult.Failure.Extractor ->
            if (toldToWait(result.detail)) {
                SelfCheckVerdict.Inconclusive("told to wait: ${result.detail}")
            } else {
                SelfCheckVerdict.Failed(result.detail)
            }
    }

    private fun judgeStreams(withUrl: Int): SelfCheckVerdict = when {
        withUrl > 0 -> SelfCheckVerdict.Proven(withUrl)
        else -> SelfCheckVerdict.Failed("extracted, but no stream carried a URL")
    }
}
