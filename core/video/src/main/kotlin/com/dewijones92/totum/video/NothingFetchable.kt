package com.dewijones92.totum.video

import com.dewijones92.totum.innertube.player.StreamingData
import com.dewijones92.totum.innertube.player.carriesN

/**
 * Why an answer that said OK left nothing to fetch, read from the answer as it came, before any solving. Links that
 * YouTube withheld and links Totum could not solve want opposite fixes (docs/todos/pi-sabr-only-videos.md). Counts
 * only: never a link, a token or a title.
 */
internal fun StreamingData.whyNothingFetchable(ciphersNamed: Int = 0): String {
    val linked = formats.count { it.url != null }
    val ciphered = formats.count { it.cipher != null }
    val bare = formats.size - linked - ciphered
    val unreadable = (ciphersNamed - ciphered).coerceIn(0, bare)
    val why = when {
        formats.isEmpty() -> "the answer listed no formats"
        linked + ciphered + unreadable > 0 -> "links came, but none could be solved"
        serverAbrStreamingUrl != null -> "SABR only, YouTube sent no links"
        else -> "YouTube sent no links and no SABR address"
    }
    return "$why (formats=${formats.size} withUrl=$linked ciphered=$ciphered unreadableCiphers=$unreadable " +
        "withN=${formats.count { it.carriesN }} noLink=${bare - unreadable} " +
        "sabrAddress=${serverAbrStreamingUrl != null} sabrConfig=${ustreamerConfig != null} " +
        "liveManifest=${liveManifestUrl != null})"
}

internal fun String.ciphersNamed(): Int = CIPHER_KEY.findAll(this).count()

private val CIPHER_KEY = Regex(""""signatureCipher"\s*:""")
