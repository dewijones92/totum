package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.VideoProfile

/** H.264 in ten bits. Hardly any TV decodes it, and many show black for it without a word. */
internal object DeepAvc {
    private const val BITS = 10

    fun bitsOf(codecs: String?): Int? = BITS.takeIf { VideoProfile.of(codecs) == VideoProfile.AVC_HIGH_10 }
}
