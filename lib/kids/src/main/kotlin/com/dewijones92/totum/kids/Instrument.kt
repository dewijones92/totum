@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids

public enum class Instrument(public val drawn: String, private val lastsMs: Int, private val pitches: List<Double>) {
    PIANO("🎹", 700, listOf(261.63, 293.66, 329.63, 392.0, 440.0)) {
        override fun struck(hz: Double) = listOf(hz to 1.0, hz * 2 to 0.35, hz * 3 to 0.12)
    },
    GUITAR("🎸", 950, listOf(130.81, 164.81, 196.0, 261.63, 329.63)) {
        override fun struck(hz: Double) = listOf(hz to 1.0, hz * 2 to 0.7, hz * 3 to 0.45, hz * 5 to 0.2)
    },
    DRUM("🥁", 260, listOf(120.0, 230.0)) {
        override fun struck(hz: Double) = listOf(hz to 1.0, hz * 1.6 to 0.4)
    },
    BELL("🔔", 900, listOf(1_050.0, 1_320.0)) {
        override fun struck(hz: Double) = listOf(hz to 1.0, hz * 2.76 to 0.5, hz * 5.4 to 0.2)
    },
    ;

    public val word: WordId get() = WordId(name.lowercase())
    public val notes: Int get() = pitches.size

    protected abstract fun struck(hz: Double): List<Pair<Double, Double>>

    private val sounds by lazy {
        pitches.map { hz -> Synth.played(struck(hz).map { (higher, loud) -> tone(0, higher, loud) }) }
    }

    public fun note(nth: Int): ShortArray = sounds[nth.mod(notes)]

    public fun song(notes: List<Int>, everyMs: Int = 330): ShortArray = Synth.played(
        notes.flatMapIndexed { at, nth ->
            struck(pitches[nth.mod(pitches.size)]).map { (higher, loud) -> tone(at * everyMs, higher, loud) }
        },
    )

    private fun tone(startsMs: Int, hz: Double, loud: Double): Tone {
        val falls = if (this == DRUM) hz * 0.5 else hz
        return Tone(startsMs, lastsMs, hz, falls, loud, breath = 0.0, struck = true, pure = true)
    }
}
