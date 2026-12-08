package com.dewijones92.totum.playback.cast

public object BufferingCause {

    public enum class Culprit { DECODER, NETWORK, UNCLEAR }

    public const val DECODER_AHEAD_MS: Long = 10_000L
    public const val NETWORK_AHEAD_MS: Long = 1_000L
    private const val MILLIS = 1_000L

    public fun of(aheadMs: Long?): Culprit = when {
        aheadMs == null -> Culprit.UNCLEAR
        aheadMs >= DECODER_AHEAD_MS -> Culprit.DECODER
        aheadMs <= NETWORK_AHEAD_MS -> Culprit.NETWORK
        else -> Culprit.UNCLEAR
    }

    public fun describe(aheadMs: Long?): String {
        if (aheadMs == null) return "buffering with the amount loaded unknown: cause unclear"
        val loaded = if (aheadMs >= DECODER_AHEAD_MS) "${aheadMs / MILLIS} s" else "$aheadMs ms"
        val verdict = when (of(aheadMs)) {
            Culprit.DECODER -> "the decoder, not the network"
            Culprit.NETWORK -> "the network"
            Culprit.UNCLEAR -> "cause unclear"
        }
        return "buffering with $loaded loaded: $verdict"
    }
}
