package com.dewijones92.totum.playback.cast.tv

/** What a person answers about a TV, and how it is said to that TV. */
public enum class StayChoice(internal val word: String) {
    MINE("mine"),
    VISIT("visit"),
    ;

    public fun from(nowMs: Long): TvStay = when (this) {
        MINE -> TvStay.Mine
        VISIT -> TvStay.Visit(nowMs + TvVisit.LONGEST_MS)
    }

    internal companion object {
        /** Null is a phone that does not ask yet. A word that is not known is a visit, never "mine". */
        fun of(word: String?): StayChoice? = word?.let { said -> entries.firstOrNull { it.word == said } ?: VISIT }
    }
}

internal val TvStay.choice: StayChoice
    get() = when (this) {
        TvStay.Mine -> StayChoice.MINE
        is TvStay.Visit -> StayChoice.VISIT
    }

/** A visit as the TV keeps it: over 24 hours after it began, and sooner when nothing was heard for 6 hours. */
public data class TvVisit(val beganMs: Long, val usedMs: Long = beganMs) {
    public val stay: TvStay.Visit get() = TvStay.Visit(beganMs + LONGEST_MS)

    internal fun isOver(nowMs: Long): Boolean = nowMs >= minOf(beganMs + LONGEST_MS, usedMs + QUIET_MS)

    /** Not while the TV's clock is before the visit: a TV that was just switched on may not know the time yet. */
    internal fun isOpen(nowMs: Long): Boolean = nowMs >= beganMs - CLOCK_MAY_BE_OFF_MS && !isOver(nowMs)

    internal fun usedAt(nowMs: Long): TvVisit = copy(usedMs = maxOf(usedMs, nowMs))

    public companion object {
        private const val HOUR_MS = 3_600_000L
        public const val LONGEST_MS: Long = 24 * HOUR_MS
        public const val QUIET_MS: Long = 6 * HOUR_MS
        internal const val CLOCK_MAY_BE_OFF_MS: Long = 2 * HOUR_MS
    }
}
