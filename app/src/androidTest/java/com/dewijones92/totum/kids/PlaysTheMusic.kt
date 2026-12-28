package com.dewijones92.totum.kids

import com.dewijones92.totum.ui.kids.A_CALL
import com.dewijones92.totum.ui.kids.KIDS_DRUM_TAG
import com.dewijones92.totum.ui.kids.KIDS_KEY_TAG
import com.dewijones92.totum.ui.kids.KIDS_SOUND_TAG

internal class PlaysTheMusic(private val games: KidsGamesShown) {

    fun theSong() = MusicMeadow.song(Step.entries.first(), games.voyage.ride).notes.forEach { key(it) }

    fun key(nth: Int) = games.touch("$KIDS_KEY_TAG$nth")

    fun thePiano() {
        theSong()
        repeat(MusicMeadow.OWN_NOTES) { key(it) }
        games.untilItEnds()
    }

    fun theEcho() {
        (1..ROUNDS).forEach(::echoes)
        games.untilItEnds()
    }

    fun echoes(beats: Int) = heardBeats(beats).forEach { games.touch("$KIDS_DRUM_TAG$it") }

    fun heardBeats(beats: Int): List<Int> {
        games.pass(LISTENS_MS)
        return games.voice.before.takeLast(beats).map { beat ->
            (0 until Instrument.DRUM.notes).first { Instrument.DRUM.note(it).contentEquals(beat) }
        }
    }

    fun theSounds() {
        repeat(ROUNDS) { sounds(heard()) }
        games.untilItEnds()
    }

    fun sounds(one: Instrument) = games.touch("$KIDS_SOUND_TAG${one.name.lowercase()}")

    fun heard(): Instrument {
        games.pass(LISTENS_MS)
        val last = games.voice.before.last()
        return Instrument.entries.first { it.song(A_CALL).contentEquals(last) }
    }

    private companion object {
        const val ROUNDS = 3
        const val LISTENS_MS = 4_500L
    }
}
