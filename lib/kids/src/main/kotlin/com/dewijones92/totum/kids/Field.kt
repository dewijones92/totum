package com.dewijones92.totum.kids

public enum class Size { SMALL, MIDDLE, BIG }

public data class Find(val what: Passenger, val at: Dot)

public data class Field(
    val finds: List<Find>,
    val tractor: Dot = GATE,
    val aboard: List<Passenger> = emptyList(),
) {
    public val waiting: List<Find> get() = finds.filter { it.what !in aboard }
    public val asked: Find? get() = waiting.firstOrNull()
    public val done: Boolean get() = asked == null

    public fun drive(to: Dot): Field {
        val met = waiting.filter { it.at.within(REACH, to) }.map(Find::what)
        return copy(tractor = to, aboard = aboard + met)
    }

    public companion object {
        public val GATE: Dot = Dot(0.08f, 0.85f)
        private const val REACH = 0.11f
    }
}

public data class Loading(val placed: Set<Size> = emptySet()) {
    public val asked: Size? get() = Size.entries.firstOrNull { it !in placed }
    public val done: Boolean get() = asked == null

    public fun fits(pumpkin: Size, wagon: Size): Boolean = pumpkin == wagon && pumpkin !in placed

    public fun put(pumpkin: Size, wagon: Size): Loading =
        if (fits(pumpkin, wagon)) copy(placed = placed + pumpkin) else this
}
