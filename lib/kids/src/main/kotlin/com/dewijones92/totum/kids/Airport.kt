package com.dewijones92.totum.kids

public enum class CaseShape { ROUND, SQUARE, THREE_CORNERED, STAR, HEART }

public data class Airport(
    val cases: List<CaseShape>,
    val holes: List<CaseShape>,
    val loaded: Set<CaseShape> = emptySet(),
    val cakeAboard: Boolean = false,
) {
    public val asked: CaseShape? get() = cases.firstOrNull { it !in loaded }
    public val cakeIsNext: Boolean get() = asked == null && !cakeAboard
    public val done: Boolean get() = asked == null && cakeAboard

    public fun fits(case: CaseShape, hole: CaseShape): Boolean = case == hole && case in cases && case !in loaded

    public fun put(case: CaseShape, hole: CaseShape): Airport =
        if (fits(case, hole)) copy(loaded = loaded + case) else this

    public fun putTheCake(): Airport = if (cakeIsNext) copy(cakeAboard = true) else this

    public companion object {
        private const val FEWEST = 3

        public fun of(ride: Int): Airport {
            val shapes = CaseShape.entries.take((FEWEST + ride).coerceAtMost(CaseShape.entries.size))
            val turned = 1 + ride % (shapes.size - 1)
            return Airport(cases = shapes, holes = shapes.drop(turned) + shapes.take(turned))
        }
    }
}
