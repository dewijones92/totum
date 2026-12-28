@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids

public enum class Noise(private val tones: List<Tone>) {
    TOOT(chord(0, 170, 415.0, 523.0, 622.0) + chord(230, 480, 415.0, 523.0, 622.0)),
    PUFF(listOf(Tone(0, 170, breath = 1.0, bright = 0.12, struck = true))),
    POP(listOf(Tone(0, 90, 260.0, 780.0, breath = 0.02, pure = true))),
    CRACK(
        listOf(0, 34, 58, 96).map {
            Tone(it, 40, loud = 1 - it / 200.0, breath = 1.0, struck = true, bright = 0.55)
        },
    ),
    SPLASH(
        listOf(Tone(0, 520, breath = 1.0, bright = 0.22, struck = true)) +
            listOf(90, 170, 240, 330).map { Tone(it, 70, 420.0 + it, 760.0 + it, loud = 0.22, pure = true) },
    ),
    BELL(
        listOf(1.0 to 1.0, 2.76 to 0.5, 5.4 to 0.22).map { (higher, loud) ->
            Tone(0, 900, 1_050.0 * higher, loud = loud, breath = 0.0, struck = true, pure = true)
        },
    ),
    CHIME(
        listOf(
            Tone(0, 140, 523.25, loud = 0.85, breath = 0.0, struck = true, pure = true),
            Tone(110, 210, 783.99, loud = 1.0, breath = 0.0, struck = true, pure = true),
        ),
    ),
    NUDGE(
        listOf(
            Tone(0, 120, 310.0, 270.0, loud = 0.75, breath = 0.06, struck = true, pure = true),
            Tone(120, 140, 260.0, 230.0, loud = 0.65, breath = 0.06, struck = true, pure = true),
        ),
    ),
    ;

    public val sound: ShortArray by lazy { Synth.played(tones) }
}

private fun chord(startsMs: Int, lastsMs: Int, vararg hz: Double): List<Tone> =
    hz.map { Tone(startsMs, lastsMs, it, breath = 0.18, bright = 0.3) }
