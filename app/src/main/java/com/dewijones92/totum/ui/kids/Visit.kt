package com.dewijones92.totum.ui.kids

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.Rounds
import com.dewijones92.totum.kids.Words

internal class Visit(private val rounds: Rounds, private val voice: KidsVoice, first: Round? = null) {
    var round: Round? by mutableStateOf(first)
        private set
    var chosen: Language? by mutableStateOf(null)
        private set
    private var said: Clip? = null

    val games: List<Game> get() = rounds.games
    val languages: List<Language> get() = rounds.languages

    fun choose(language: Language?) {
        Diag.log(KidsCorner.TAG, "the games are in ${language?.englishName ?: "every language in turn"} now")
        chosen = language
        voice.say(listOfNotNull(language).ifEmpty { languages }.map(::hello))
    }

    fun play(game: Game) {
        val next = rounds.next(game, chosen) ?: return
        Diag.log(KidsCorner.TAG, "a round of ${game.name.lowercase()} in ${next.language.englishName}")
        said = null
        round = next
        voice.say(listOfNotNull(next.question))
    }

    fun tap(spot: Int) {
        val turn = round?.tap(spot) ?: return
        round = turn.round
        said = turn.say.lastOrNull() ?: said
        voice.say(turn.say)
    }

    fun others(round: Round): List<Language> = rounds.others(round)

    fun turn(to: Language? = null) {
        val now = round ?: return
        val next = rounds.turned(now, to ?: rounds.others(now).firstOrNull()) ?: return
        Diag.log(KidsCorner.TAG, "the round goes on in ${next.language.englishName}")
        round = next
        if (chosen != null) chosen = next.language
        said = said?.copy(language = next.language)
        voice.say(listOf(next.question ?: said ?: hello(next.language)))
    }

    fun leave() {
        voice.stop()
        round = null
    }

    fun over() {
        round = null
    }

    private fun hello(language: Language) = Clip(Words.greeting.id, language)
}
