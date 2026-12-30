package com.dewijones92.totum.kids

public enum class Movement { TOUCH, DRAG, WIPE, TURN, DRAW, LISTEN }

public enum class Act(public val movement: Movement) {
    MAP(Movement.TOUCH),
    HEAR(Movement.TOUCH),
    FIND(Movement.LISTEN),
    COUNT(Movement.TOUCH),
    PAIRS(Movement.TOUCH),
    DRIVE(Movement.DRAG),
    LOAD(Movement.DRAG),
    EGGS(Movement.DRAG),
    STIR(Movement.TURN),
    OVEN(Movement.DRAG),
    ICING(Movement.DRAW),
    FRUIT(Movement.DRAG),
    CANDLES(Movement.DRAG),
    WHALES(Movement.TOUCH),
    BLOW(Movement.WIPE),
    DIG(Movement.WIPE),
    JOIN(Movement.DRAG),
    FEED(Movement.DRAG),
    HATCH(Movement.WIPE),
    SHAPES(Movement.DRAG),
    COLOURS(Movement.DRAG),
    WASH(Movement.WIPE),
    STACK(Movement.DRAG),
    PLAY(Movement.TOUCH),
    STRUM(Movement.WIPE),
    ECHO(Movement.LISTEN),
    ALIKE(Movement.LISTEN),
    FISH(Movement.DRAG),
    TRACE(Movement.DRAW),
    STEER(Movement.DRAG),
    CONNECT(Movement.TOUCH),
    SERVE(Movement.DRAG),
    PATTERN(Movement.TOUCH),
    MIX(Movement.DRAG),
    COMFORT(Movement.DRAG),
    CLIMB(Movement.DRAG),
    LIGHT(Movement.TOUCH),
    ROLL(Movement.TOUCH),
    TOOT(Movement.TOUCH),
}

public enum class Cue { NONE, GLOW, HAND }

public data class Guide(val times: Int, val misses: Int = 0, val asked: Int = 0) {
    private val now: Boolean get() = asked > 0 || misses >= MISSES

    public val known: Boolean get() = times >= KNOWN

    public val glowsAfterMs: Long get() = if (now || !known) 0 else QUIET_MS

    public val handAfterMs: Long
        get() = when {
            now -> 0
            times == 0 -> FIRST_TIME_MS
            known -> LATER_MS
            else -> SOON_MS
        }

    public val againAfterMs: Long get() = if (known) LATER_MS else SOON_MS

    public val shownTimes: Int get() = if (known) SHOWN_TIMES else SHOWN_TIMES + 1

    public companion object {
        public const val KNOWN: Int = 3
        public const val FIRST_TIME_MS: Long = 1_200
        public const val SOON_MS: Long = 5_000
        public const val LATER_MS: Long = 8_000
        public val ASKS_AFTER_MS: List<Long> = listOf(6_000, 14_000, 28_000)
        private const val QUIET_MS = 4_000L
        private const val MISSES = 2
        private const val SHOWN_TIMES = 2
    }
}

public val Game.act: Act
    get() = when (this) {
        Game.LISTEN -> Act.HEAR
        Game.FIND -> Act.FIND
        Game.COUNT -> Act.COUNT
        Game.PAIRS -> Act.PAIRS
    }

public fun Round.shownSpot(times: Int, asked: Int): Int? = when (this) {
    is ListenRound -> pictures.indices.firstOrNull { it !in heard }
    is CountRound -> numbers.indices.firstOrNull { it !in counted }
    is FindRound -> targetSpot.takeIf { it >= 0 && (hintReady || asked >= ASKED_TWICE || times == 0 && found == 0) }
    is PairsRound -> when (turned.size) {
        0 -> cards.indices.firstOrNull { !faceUp(it) }
        1 -> partnerOf(turned.single()).takeIf { times == 0 && matched.isEmpty() || asked >= ASKED_TWICE }
        else -> null
    }
}

public fun Round.asksAgain(): Clip? = when (this) {
    is ListenRound -> pictures.indices.firstOrNull { it !in heard }?.let { pictures[it].word.clip(language) }
    is CountRound -> numbers.getOrNull(counted.size)?.clip(language)
    is FindRound -> question
    is PairsRound -> turned.singleOrNull()?.let { cards[it].word.clip(language) }
}

private const val ASKED_TWICE = 2
