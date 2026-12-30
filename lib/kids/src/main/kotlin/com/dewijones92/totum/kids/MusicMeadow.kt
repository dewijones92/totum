@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids

import kotlin.random.Random

public data class Song(val notes: List<Int>, val played: Int = 0) {
    public val asked: Int? get() = notes.getOrNull(played)
    public val done: Boolean get() = asked == null

    public fun play(key: Int): Song = if (key == asked) copy(played = played + 1) else this
}

public data class Strumming(val strums: Int, val strings: Int, val done: Int = 0, val crossed: Set<Int> = emptySet()) {
    public val over: Boolean get() = done >= strums

    public fun cross(string: Int): Strumming {
        if (over || string !in 0 until strings) return this
        val now = crossed + string
        return if (now.size == strings) copy(done = done + 1, crossed = emptySet()) else copy(crossed = now)
    }
}

public data class Echo(val patterns: List<List<Int>>, val nth: Int = 0, val played: Int = 0, val slips: Int = 0) {
    public val pattern: List<Int> get() = patterns.getOrElse(nth) { emptyList() }
    public val asked: Int? get() = pattern.getOrNull(played)
    public val done: Boolean get() = nth >= patterns.size

    public fun beat(pad: Int): Echo = when {
        done -> this
        pad != asked -> copy(played = 0, slips = slips + 1)
        played + 1 == pattern.size -> copy(nth = nth + 1, played = 0)
        else -> copy(played = played + 1)
    }

    public fun again(): Echo = copy(played = 0)
}

public data class Alike(val sounds: Instrument, val among: List<Instrument>)

public data class SameSound(val asks: List<Alike>, val nth: Int = 0) {
    public val asked: Alike? get() = asks.getOrNull(nth)
    public val done: Boolean get() = asked == null

    public fun choose(one: Instrument): SameSound = if (one == asked?.sounds) copy(nth = nth + 1) else this
}

public object MusicMeadow {
    public const val OWN_NOTES: Int = 5
    public const val STRINGS: Int = 4
    private val SONGS = listOf(
        listOf(2, 3, 4, 3, 2, 1, 0, 0),
        listOf(0, 1, 2, 2, 3, 2, 1, 0),
        listOf(4, 3, 2, 3, 4, 4, 2, 0),
        listOf(0, 2, 1, 3, 2, 4, 1, 0),
        listOf(3, 3, 4, 2, 1, 2, 1, 0),
        listOf(1, 2, 0, 1, 3, 4, 2, 0),
    )

    public fun song(step: Step, ride: Int): Song =
        Song(SONGS[ride.mod(SONGS.size)].take((3 + step.ordinal).coerceAtMost(SONGS.first().size)))

    public fun strums(step: Step): Strumming = Strumming(strums = 3 + step.ordinal / 2, strings = STRINGS)

    public fun echo(step: Step, random: Random): Echo {
        val first = 1 + step.ordinal / 3
        return Echo(List(3) { nth -> List(first + nth) { random.nextInt(Instrument.DRUM.notes) } })
    }

    public fun sameSounds(step: Step, random: Random): SameSound {
        val among = (2 + step.ordinal / 2).coerceAtMost(Instrument.entries.size)
        return SameSound(
            Instrument.entries.shuffled(random).take(3).map { sounds ->
                val others = (Instrument.entries - sounds).shuffled(random).take(among - 1)
                Alike(sounds, (others + sounds).shuffled(random))
            },
        )
    }
}
