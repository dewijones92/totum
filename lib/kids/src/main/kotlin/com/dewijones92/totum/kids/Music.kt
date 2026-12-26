@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids

public enum class PianoKey(hz: Double) {
    DO(523.25),
    RE(587.33),
    MI(659.26),
    SOL(783.99),
    LA(880.0),
    ;

    public val high: Float get() = ordinal / (entries.size - 1f)

    public val sound: ShortArray by lazy {
        Synth.played(
            listOf(
                Tone(0, 900, hz, breath = 0.0, struck = true),
                Tone(0, 420, hz * 2, loud = 0.25, breath = 0.0, struck = true, pure = true),
                Tone(0, 40, loud = 0.12, breath = 1.0, struck = true, bright = 0.3),
            ),
        )
    }
}

public enum class GuitarString(hz: Double) {
    LOWEST(261.63),
    LOW(329.63),
    HIGH(392.0),
    HIGHEST(523.25),
    ;

    public val sound: ShortArray by lazy {
        Synth.played(
            listOf(
                Tone(0, 760, hz, breath = 0.0, struck = true),
                Tone(0, 300, hz * 3, loud = 0.3, breath = 0.0, struck = true, pure = true),
                Tone(0, 24, loud = 0.3, breath = 1.0, struck = true, bright = 0.7),
            ),
        )
    }
}

public data class Tune(val keys: List<PianoKey>) {
    init {
        require(keys.isNotEmpty())
    }

    public companion object {
        private val WHOLE = listOf(
            PianoKey.MI, PianoKey.SOL, PianoKey.LA, PianoKey.SOL, PianoKey.MI,
            PianoKey.RE, PianoKey.MI, PianoKey.DO,
            PianoKey.RE, PianoKey.MI, PianoKey.SOL, PianoKey.RE, PianoKey.DO,
        )
        private val LONG = listOf(5, 8, 13)

        public fun of(ride: Int): Tune = Tune(WHOLE.take(LONG[ride.coerceIn(LONG.indices)]))
    }
}

public data class Playing(val tune: Tune, val played: Int = 0) {
    public val asked: PianoKey? get() = tune.keys.getOrNull(played)
    public val done: Boolean get() = asked == null

    public fun press(key: PianoKey): Playing = if (key == asked) copy(played = played + 1) else this
}
