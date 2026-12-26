package com.dewijones92.totum.ui.kids

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Effort
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Pick
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.Rounds
import com.dewijones92.totum.kids.mango.Happening

internal class Visit(
    private val rounds: Rounds,
    private val voice: KidsVoice,
    first: Round? = null,
    private val played: (Round, Effort) -> Boolean = { _, _ -> false },
) {
    var round: Round? by mutableStateOf(first)
        private set
    var chosen: Language? by mutableStateOf(null)
        private set
    private var said: Clip? = null
    private var effort = Effort()
    var tells: (Happening) -> Unit = {}
    var pennant: Game? by mutableStateOf(null)
        private set

    fun fits(low: Boolean) {
        rounds.mostPairs = if (low) PAIRS_ON_A_LOW_SCREEN else Rounds.ALL_PAIRS
    }

    val games: List<Game> get() = rounds.games
    val languages: List<Language> get() = rounds.languages

    fun pennants(game: Game): Int = rounds.pennants(game)

    fun goodNight(before: Language?): Clip? = rounds.goodNight(chosen ?: before)

    fun choose(language: Language?) {
        Diag.log(KidsCorner.TAG, "the games are in ${language?.englishName ?: "every language in turn"} now")
        chosen = language
        sayOnly(listOfNotNull(language).ifEmpty { languages }.mapNotNull(rounds::greeting))
    }

    fun play(game: Game) {
        val next = rounds.next(game, chosen) ?: return
        Diag.log(KidsCorner.TAG, "a round of ${game.name.lowercase()} in ${next.language.englishName}")
        said = null
        effort = Effort()
        pennant = null
        round = next
        voice.say(listOfNotNull(next.question))
    }

    fun tap(spot: Int) {
        val before = round ?: return
        val turn = before.tap(spot)
        round = turn.round
        effort = effort.after(before, spot, turn.round)
        said = turn.say.lastOrNull() ?: said
        voice.say(turn.say)
        val higher = turn.round.finished && !before.finished && played(turn.round, effort)
        if (higher) pennant = turn.round.game
        tells(
            when {
                higher -> Happening.StopDone
                turn.pick == Pick.RIGHT -> Happening.Right
                turn.pick == Pick.SOMETHING_ELSE -> Happening.SomethingElse
                else -> Happening.Touched
            },
        )
    }

    fun others(round: Round): List<Language> = rounds.others(round)

    fun turn(to: Language? = null) {
        val now = round ?: return
        val next = rounds.turned(now, to ?: rounds.others(now).firstOrNull()) ?: return
        Diag.log(KidsCorner.TAG, "the round goes on in ${next.language.englishName}")
        round = next
        if (chosen != null) chosen = next.language
        said = now.words.firstOrNull { it.clip(now.language) == said }?.clip(next.language)
        sayOnly(listOfNotNull(next.question ?: said ?: rounds.greeting(next.language)))
    }

    private fun sayOnly(clips: List<Clip>) = if (clips.isEmpty()) voice.stop() else voice.say(clips)

    fun leave() {
        voice.stop()
        round = null
    }

    fun over() {
        round = null
    }
}

private const val PAIRS_ON_A_LOW_SCREEN = 4
