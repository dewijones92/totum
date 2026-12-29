package com.dewijones92.totum.kids

public data class RainbowRide(val along: Float = 0f) {
    public val aboard: Int get() = ((along + A_HAIR) * (GUESTS + 1)).toInt().coerceAtMost(GUESTS)
    public val done: Boolean get() = along >= 1f

    public fun to(share: Float): RainbowRide =
        if (share > along && share - along < A_STRETCH) copy(along = if (share >= NEARLY_THERE) 1f else share) else this

    public fun onward(): RainbowRide = copy(along = ((aboard + 1f) / (GUESTS + 1)).coerceAtMost(1f))

    public companion object {
        public const val GUESTS: Int = Voyage.COLOURS
        private const val A_STRETCH = 0.2f
        private const val NEARLY_THERE = 0.93f
        private const val A_HAIR = 0.001f
    }
}

public object Festival {
    public const val FIREWORKS: Int = 6
    public val GUESTS: List<Passenger.Ours> = listOf(
        "🎂" to "cake",
        "🦕" to "dinosaur",
        "castle" to "castle",
        "🎸" to "guitar",
        "🐳" to "whale",
        "🏮" to "lantern",
    ).map { (drawn, word) -> Passenger.Ours(drawn, WordId(word)) }
}
