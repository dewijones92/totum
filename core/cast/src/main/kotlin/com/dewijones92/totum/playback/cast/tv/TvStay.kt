package com.dewijones92.totum.playback.cast.tv

/** How long a TV may stay let in: a person's own, or a visit, which ends by itself (ADRs 332, 353). */
public sealed interface TvStay {

    public data object Mine : TvStay

    public data class Visit(val untilMs: Long) : TvStay

    public companion object {
        private const val MS_PER_S = 1_000L

        /**
         * What the gate says, in seconds that are left, since two clocks can differ. Anything not understood is a
         * visit, and one that is over when the gate named no time.
         */
        public fun of(stay: String?, leftS: Long?, nowMs: Long): TvStay = when (StayChoice.of(stay)) {
            StayChoice.MINE -> Mine
            else -> Visit(nowMs + (leftS ?: 0).coerceIn(0, TvVisit.LONGEST_MS / MS_PER_S) * MS_PER_S)
        }
    }
}
