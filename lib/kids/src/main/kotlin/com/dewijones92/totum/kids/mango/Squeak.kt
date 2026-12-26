@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.OwnTake
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

internal data class Chirp(
    val startsMs: Int,
    val lastsMs: Int,
    val fromHz: Double,
    val toHz: Double,
    val loud: Double = 1.0,
    val breath: Double = 0.04,
    val wobbleHz: Double = 0.0,
)

public object Squeak {
    public const val RATE: Int = OwnTake.RATE
    public const val LOUDEST: Double = 0.3

    public fun of(mood: Mood): ShortArray? = when (mood) {
        is Mood.Tickled -> GIGGLES[mood.nth.mod(GIGGLES.size)]
        Mood.Cheers -> HURRAY
        Mood.Surprised -> OH
        Mood.Curious -> HM
        Mood.Yawns -> YAWN
        Mood.Slides -> WHEE
        else -> null
    }?.let(::sung)

    internal fun sung(chirps: List<Chirp>): ShortArray {
        val sound = DoubleArray(chirps.maxOf { it.startsMs + it.lastsMs } * RATE / 1_000)
        chirps.forEach { it.addTo(sound) }
        val highest = sound.maxOf { abs(it) }.coerceAtLeast(1e-6)
        return ShortArray(sound.size) { (sound[it] / highest * LOUDEST * Short.MAX_VALUE).toInt().toShort() }
    }

    private fun Chirp.addTo(sound: DoubleArray) {
        val random = Random(startsMs * 31 + lastsMs)
        val first = startsMs * RATE / 1_000
        val count = minOf(lastsMs * RATE / 1_000, sound.size - first)
        var turned = 0.0
        repeat(count) { nth ->
            val share = nth / count.toDouble()
            val wobble = 1 + 0.035 * sin(2 * PI * wobbleHz * nth / RATE)
            turned += 2 * PI * (fromHz + (toHz - fromHz) * share * share * (3 - 2 * share)) * wobble / RATE
            val voice = sin(turned) + 0.42 * sin(2 * turned) + 0.2 * sin(3 * turned) + 0.08 * sin(4 * turned)
            val air = random.nextDouble(-1.0, 1.0) * breath
            val swells = sin(PI * share.coerceIn(0.0, 1.0)).let { tanh(it * 3.2) }
            sound[first + nth] += (voice + air) * swells * loud
        }
    }

    private fun laugh(vararg hz: Int, everyMs: Int = 135): List<Chirp> = hz.mapIndexed { nth, high ->
        Chirp(nth * everyMs, everyMs - 30, high * 1.22, high * 0.86, loud = 1.0 - nth * 0.09, breath = 0.1)
    }

    private val GIGGLES = listOf(
        laugh(760, 820, 780, 720, 640),
        laugh(620, 900, 640, 880, everyMs = 150),
        listOf(Chirp(0, 190, 520.0, 1_050.0)) + laugh(930, 900, 820).map { it.copy(startsMs = it.startsMs + 230) },
        laugh(980, 940, 900, 860, 800, 720, everyMs = 95),
        listOf(Chirp(0, 120, 700.0, 760.0), Chirp(170, 330, 640.0, 980.0, wobbleHz = 17.0)),
    )
    private val HURRAY = listOf(Chirp(0, 150, 560.0, 720.0), Chirp(180, 420, 720.0, 1_080.0, wobbleHz = 9.0))
    private val OH = listOf(Chirp(0, 260, 480.0, 1_020.0, breath = 0.08))
    private val HM = listOf(Chirp(0, 330, 430.0, 620.0, loud = 0.7))
    private val YAWN = listOf(Chirp(0, 1_250, 640.0, 300.0, loud = 0.7, breath = 0.22, wobbleHz = 3.0))
    private val WHEE = listOf(Chirp(0, 1_050, 620.0, 1_120.0, wobbleHz = 6.0))
}
