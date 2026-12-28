@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Synth
import com.dewijones92.totum.kids.Tone

public object Squeak {
    public fun of(mood: Mood): ShortArray? = when (mood) {
        is Mood.Tickled -> GIGGLES[mood.nth.mod(GIGGLES.size)]
        Mood.Cheers -> HURRAY
        Mood.Surprised -> OH
        Mood.Curious -> HM
        Mood.Yawns -> YAWN
        Mood.Slides -> WHEE
        else -> null
    }?.let(Synth::played)

    private fun laugh(vararg hz: Int, everyMs: Int = 135): List<Tone> = hz.mapIndexed { nth, high ->
        Tone(nth * everyMs, everyMs - 30, high * 1.22, high * 0.86, loud = 1.0 - nth * 0.09, breath = 0.1)
    }

    private val GIGGLES = listOf(
        laugh(760, 820, 780, 720, 640),
        laugh(620, 900, 640, 880, everyMs = 150),
        listOf(Tone(0, 190, 520.0, 1_050.0)) + laugh(930, 900, 820).map { it.copy(startsMs = it.startsMs + 230) },
        laugh(980, 940, 900, 860, 800, 720, everyMs = 95),
        listOf(Tone(0, 120, 700.0, 760.0), Tone(170, 330, 640.0, 980.0, wobbleHz = 17.0)),
    )
    private val HURRAY = listOf(Tone(0, 150, 560.0, 720.0), Tone(180, 420, 720.0, 1_080.0, wobbleHz = 9.0))
    private val OH = listOf(Tone(0, 260, 480.0, 1_020.0, breath = 0.08))
    private val HM = listOf(Tone(0, 330, 430.0, 620.0, loud = 0.7))
    private val YAWN = listOf(Tone(0, 1_250, 640.0, 300.0, loud = 0.7, breath = 0.22, wobbleHz = 3.0))
    private val WHEE = listOf(Tone(0, 1_050, 620.0, 1_120.0, wobbleHz = 6.0))
}
