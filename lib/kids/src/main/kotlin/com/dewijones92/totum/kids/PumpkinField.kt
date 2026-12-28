package com.dewijones92.totum.kids

public enum class PumpkinSize { SMALL, MIDDLE, BIG }

public data class Find(val what: Passenger, val at: Dot)

public data class PumpkinField(
    val finds: List<Find>,
    val tractor: Dot = GATE,
    val aboard: List<Passenger> = emptyList(),
) {
    public val waiting: List<Find> get() = finds.filter { it.what !in aboard }
    public val asked: Find? get() = waiting.firstOrNull()
    public val done: Boolean get() = asked == null

    public fun drive(to: Dot): PumpkinField {
        val met = waiting.filter { it.at.within(REACH, to) }.map(Find::what)
        return copy(tractor = to, aboard = aboard + met)
    }

    public companion object {
        public val GATE: Dot = Dot(0.34f, 0.96f)
        public val PUMPKIN: Passenger = Passenger.Ours("pumpkin", WordId("pumpkin"))
        private const val REACH = 0.13f
        private val VISITORS = listOf(
            listOf("🐔" to "hen", "🐮" to "cow"),
            listOf("🦆" to "duck", "🐑" to "sheep"),
            listOf("🐴" to "horse", "🐰" to "rabbit"),
        )
        private val PLACES = listOf(Dot(0.78f, 0.72f), Dot(0.45f, 0.66f), Dot(0.86f, 0.98f))

        internal val DIFFERENT_RIDES = VISITORS.size

        internal fun visitors(ride: Int): List<Passenger.Ours> =
            VISITORS[ride % VISITORS.size].map { (drawn, word) -> Passenger.Ours(drawn, WordId(word)) }

        public fun of(ride: Int): PumpkinField {
            val friends = visitors(ride)
            val places = PLACES.indices.map { PLACES[(it + ride) % PLACES.size] }
            return PumpkinField((listOf(PUMPKIN) + friends).zip(places, ::Find))
        }
    }
}

public data class Loading(val placed: Set<PumpkinSize> = emptySet()) {
    public val asked: PumpkinSize? get() = PumpkinSize.entries.firstOrNull { it !in placed }
    public val done: Boolean get() = asked == null

    public fun fits(pumpkin: PumpkinSize, wagon: PumpkinSize): Boolean = pumpkin == wagon && pumpkin !in placed

    public fun put(pumpkin: PumpkinSize, wagon: PumpkinSize): Loading =
        if (fits(pumpkin, wagon)) copy(placed = placed + pumpkin) else this
}
