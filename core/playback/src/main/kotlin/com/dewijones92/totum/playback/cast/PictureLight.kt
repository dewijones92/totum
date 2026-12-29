package com.dewijones92.totum.playback.cast

import android.media.MediaFormat

/** How the light of a decoded picture is written down. The converted one is always [SDR]. */
internal enum class PictureLight(val shader: String) {
    SDR(""),
    PQ(PQ_TO_NITS),
    HLG(HLG_TO_NITS),
    ;

    companion object {
        /** What the decoder says of its output counts. A decoder that made it SDR, as it was asked, says that there. */
        fun of(decoded: MediaFormat, source: MediaFormat): PictureLight =
            when (decoded.transfer() ?: source.transfer()) {
                MediaFormat.COLOR_TRANSFER_ST2084 -> PQ
                MediaFormat.COLOR_TRANSFER_HLG -> HLG
                else -> SDR
            }

        private fun MediaFormat.transfer(): Int? = MediaFormat.KEY_COLOR_TRANSFER.let {
            if (containsKey(it)) getInteger(it) else null
        }
    }
}

private const val PQ_TO_NITS = """
vec3 nits(vec3 said) {
    vec3 p = pow(said, vec3(1.0 / 78.84375));
    return 10000.0 * pow(max(p - 0.8359375, 0.0) / (18.8515625 - 18.6875 * p), vec3(1.0 / 0.1593017578125));
}
"""

private const val HLG_TO_NITS = """
vec3 nits(vec3 said) {
    vec3 low = said * said / 3.0;
    vec3 high = (exp((said - 0.55991073) / 0.17883277) + 0.28466892) / 12.0;
    vec3 scene = mix(low, high, step(0.5, said));
    float y = max(dot(scene, vec3(0.2627, 0.6780, 0.0593)), 0.0001);
    return 1000.0 * pow(y, 0.2) * scene;
}
"""
