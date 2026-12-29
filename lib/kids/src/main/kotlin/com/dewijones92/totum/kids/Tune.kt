@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

public enum class Tune(private val halfBeatMs: Int, private val sung: String, private val below: String) {
    MAP(
        halfBeatMs = 300,
        sung = "C5 - E5 - G5 - E5 - | A5 - G5 - E5 - - - | F5 - A5 - G5 - E5 - | D5 - E5 - D5 - - - | " +
            "C5 - E5 - G5 - E5 - | A5 - C6 - G5 - - - | F5 - E5 - D5 - G4 - | C5 - - - - - - -",
        below = "C3 - G3 - E3 - G3 - | A2 - E3 - C3 - E3 - | F2 - C3 - C3 - G3 - | G2 - D3 - B2 - D3 - | " +
            "C3 - G3 - E3 - G3 - | A2 - E3 - C3 - G3 - | F2 - C3 - G2 - D3 - | C3 - G3 - C3 - - -",
    ),
    GAMES(
        halfBeatMs = 270,
        sung = "G4 B4 D5 - B4 - G4 - | A4 C5 E5 - D5 - - - | D5 E5 D5 B4 G4 - B4 - | A4 - B4 - A4 - - - | " +
            "G4 B4 D5 - G5 - D5 - | E5 - C5 - A4 - - - | B4 - D5 - C5 - A4 - | G4 - - - - - - -",
        below = "G2 - D3 - B2 - D3 - | C3 - G3 - D3 - A3 - | G2 - D3 - B2 - D3 - | D3 - A3 - D3 - - - | " +
            "G2 - D3 - B2 - D3 - | C3 - G3 - A2 - E3 - | D3 - A3 - D3 - A3 - | G2 - D3 - G2 - - -",
    ),
    BIRTHDAY(
        halfBeatMs = 285,
        sung = "F5 - C5 - A4 - | Bb4 - D5 - - - | C5 - E5 - G5 - | F5 - A5 - - - | " +
            "F5 - A5 - C6 - | D5 - F5 - - - | E5 - G5 - Bb4 - | A4 - F4 - - - | " +
            "Bb4 - D5 - F5 - | A4 - C5 - - - | G4 - Bb4 - E5 - | F5 - - - - -",
        below = "F2 - A3 - C4 - | Bb2 - F3 - D3 - | C3 - G3 - E3 - | F2 - C3 - A3 - | " +
            "F2 - A3 - C4 - | Bb2 - F3 - D3 - | C3 - G3 - E3 - | F2 - C3 - A3 - | " +
            "Bb2 - F3 - D3 - | F2 - C3 - A3 - | C3 - G3 - E3 - | F2 - C3 - - -",
    ),
    VALLEY(
        halfBeatMs = 310,
        sung = "D4 - F4 - A4 - F4 - | G4 - F4 - D4 - - - | D4 - F4 - A4 - C5 - | A4 - G4 - A4 - - - | " +
            "C5 - A4 - G4 - F4 - | G4 - A4 - F4 - - - | D4 F4 G4 - F4 - E4 - | D4 - - - - - - -",
        below = "D2 - D2 - A2 - D3 - | G2 - G2 - D3 - B2 - | D2 - D2 - A2 - D3 - | A2 - E3 - A2 - - - | " +
            "F2 - C3 - F2 - C3 - | G2 - D3 - Bb2 - F3 - | G2 - D3 - A2 - A2 - | D2 - A2 - D3 - - -",
    ),
    HARBOUR(
        halfBeatMs = 230,
        sung = "G4 - C5 C5 D5 - | E5 - C5 G4 - - | A4 - C5 F5 - E5 | D5 - - - - - | " +
            "G4 - C5 C5 D5 - | E5 - G5 E5 - C5 | D5 - B4 G4 - B4 | C5 - - - - -",
        below = "C3 - G3 E3 - G3 | C3 - G3 E3 - G3 | F2 - C3 A2 - C3 | G2 - D3 B2 - D3 | " +
            "C3 - G3 E3 - G3 | A2 - E3 C3 - E3 | G2 - D3 G2 - D3 | C3 - G3 C3 - -",
    ),
    MEADOW(
        halfBeatMs = 240,
        sung = "E5 - G5 - A5 G5 E5 - | C5 - D5 - E5 - - - | D5 - E5 - G5 E5 D5 - | C5 - A4 - G4 - - - | " +
            "E5 - G5 - A5 G5 E5 - | G5 - A5 - C6 - - - | A5 G5 E5 - D5 - E5 - | C5 - - - C5 - - -",
        below = "C3 - G3 - E3 - G3 - | A2 - E3 - C3 - E3 - | G2 - D3 - B2 - D3 - | F2 - C3 - G2 - D3 - | " +
            "C3 - G3 - E3 - G3 - | E3 - B3 - A2 - E3 - | F2 - C3 - G2 - D3 - | C3 - G3 - C3 - - -",
    ),
    SEA(
        halfBeatMs = 330,
        sung = "G4 - - B4 - D5 | E5 - - D5 - - | C5 - - E5 - G5 | F5 - - D5 - - | " +
            "G4 - - B4 - D5 | G5 - - E5 - C5 | B4 - D5 A4 - B4 | G4 - - - - -",
        below = "G2 - D3 - B3 - | C3 - G3 - E3 - | A2 - E3 - C4 - | D3 - A3 - F3 - | " +
            "G2 - D3 - B3 - | C3 - G3 - E3 - | D3 - A3 - D3 - | G2 - D3 - G2 -",
    ),
    MARKET(
        halfBeatMs = 280,
        sung = "A4 - C5 - D5 - E5 - | G5 - E5 - D5 - - - | E5 - G5 A5 G5 - E5 - | D5 - C5 - A4 - - - | " +
            "C5 - D5 - E5 - G5 - | A5 - G5 E5 D5 - - - | E5 - D5 C5 A4 - C5 - | A4 - - - - - - -",
        below = "A2 - E3 - A3 - E3 - | C3 - G3 - D3 - A3 - | A2 - E3 - C3 - G3 - | D3 - A3 - A2 - E3 - | " +
            "F2 - C3 - C3 - G3 - | F2 - C3 - D3 - A3 - | E3 - B3 - A2 - E3 - | A2 - E3 - A2 - - -",
    ),
    FESTIVAL(
        halfBeatMs = 250,
        sung = "C5 E5 G5 - G5 A5 G5 - | F5 A5 C6 - A5 - - - | G5 E5 C5 E5 D5 - G5 - | E5 - C5 - - - - - | " +
            "C5 E5 G5 - G5 A5 G5 - | F5 A5 C6 - B5 - A5 - | G5 - E5 F5 D5 - B4 - | C5 - G4 - C5 - - -",
        below = "C3 - G3 - C3 - G3 - | F2 - C3 - F2 - C3 - | C3 - G3 - G2 - D3 - | C3 - G3 - E3 - G3 - | " +
            "C3 - G3 - C3 - G3 - | F2 - C3 - G2 - D3 - | C3 - G3 - G2 - D3 - | C3 - G2 - C3 - - -",
    ),
    PARTY(
        halfBeatMs = 260,
        sung = "D5 E5 G5 E5 D5 - B4 - | A4 B4 D5 B4 A4 - G4 - | D5 E5 G5 A5 B5 - A5 - | G5 - E5 - D5 - - - | " +
            "B5 - A5 G5 E5 - G5 - | D5 E5 D5 B4 A4 - B4 - | G4 A4 B4 D5 E5 - D5 - | G5 - - - G5 - - -",
        below = "G2 - D3 - G2 - D3 - | D3 - A2 - D3 - A2 - | G2 - D3 - E3 - B2 - | C3 - G2 - D3 - A2 - | " +
            "E3 - B2 - E3 - B2 - | G2 - D3 - D3 - A2 - | E3 - B2 - C3 - D3 - | G2 - D3 - G2 - - -",
    ),
    ;

    public val beatMs: Int get() = halfBeatMs * 2

    internal val steps: Int by lazy { notes(sung).size }

    internal val inTime: Boolean get() = notes(sung).size == notes(below).size

    public fun wav(): ByteArray = OwnTake.asWav(played(), RATE)

    internal fun played(): ShortArray {
        val step = RATE * halfBeatMs / 1_000
        val sound = DoubleArray(step * steps)
        notes(sung).forEachIndexed { nth, hz -> hz?.let { sound.struck(nth * step, it, loud = 1.0, RINGS_S) } }
        notes(below).forEachIndexed { nth, hz -> hz?.let { sound.struck(nth * step, it, loud = 0.55, RINGS_S) } }
        val fade = RATE / 4
        repeat(fade) { sound[sound.lastIndex - it] *= it / fade.toDouble() }
        val gain = LOUDEST / sound.maxOf { abs(it) }
        return ShortArray(sound.size) { (sound[it] * gain * Short.MAX_VALUE).toInt().toShort() }
    }

    public companion object {
        internal const val RATE = 24_000
        internal const val LOUDEST = 0.11
        private const val RINGS_S = 0.55
        private const val SOFTENS = 90
        private val HARMONICS = listOf(1 to 1.0, 2 to 0.32, 3 to 0.1)
        private val STEPS = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11)

        private fun notes(line: String): List<Double?> =
            line.split(' ').filter { it != "|" && it.isNotEmpty() }.map { if (it == "-") null else hertz(it) }

        internal fun hertz(note: String): Double {
            val flat = if ('b' in note) 1 else 0
            val step = STEPS.getValue(note.first()) - flat + 12 * note.last().digitToInt()
            return 440.0 * 2.0.pow((step - 57) / 12.0)
        }

        private fun DoubleArray.struck(from: Int, hz: Double, loud: Double, ringsS: Double) {
            HARMONICS.forEach { (nth, share) ->
                val turn = 2 * PI * hz * nth / RATE
                val stays = exp(-nth / (ringsS * RATE))
                val again = 2 * stays * cos(turn)
                var before = 0.0
                var now = stays * sin(turn) * loud * share
                for (at in from until size) {
                    this[at] += before * minOf(1.0, (at - from) / SOFTENS.toDouble())
                    val next = again * now - stays * stays * before
                    before = now
                    now = next
                }
            }
        }
    }
}
