package com.dewijones92.totum.ui.kids

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Effort
import com.dewijones92.totum.kids.FindRound
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.PairsRound
import com.dewijones92.totum.kids.Pick
import com.dewijones92.totum.kids.Reward
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.RoundStreak
import com.dewijones92.totum.kids.Rounds
import com.dewijones92.totum.kids.asksAgain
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
    var feedback: TapFeedback? by mutableStateOf(null)
        private set
    var streak: RoundStreak by mutableStateOf(RoundStreak())
        private set
    var rewards: Set<Reward> by mutableStateOf(rounds.rewards())
        private set
    private var feedbackToken = 0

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
        feedback = null
        streak = RoundStreak()
        round = next
        voice.say(listOfNotNull(next.question))
    }

    fun tap(spot: Int) {
        val before = round ?: return
        val turn = before.tap(spot)
        round = turn.round
        effort = effort.after(before, spot, turn.round)
        streak = effort.streak
        feedback = nextFeedback(before, spot, turn.round, turn.pick)
        said = turn.say.lastOrNull() ?: said
        voice.say(turn.say, after = PICK_NOISE[turn.pick]?.sound)
        val justFinished = turn.round.finished && !before.finished
        val higher = justFinished && played(turn.round, effort)
        if (justFinished) rewards = rounds.rewards()
        if (higher) pennant = turn.round.game
        tells(happeningFor(higher, turn.pick))
    }

    private fun nextFeedback(before: Round, spot: Int, now: Round, pick: Pick): TapFeedback? {
        val previous = feedback?.takeIf { it.page == before.page }
        val wrongs = previous?.wrongSpots.orEmpty()
        return when (pick) {
            Pick.RIGHT -> TapFeedback(
                page = before.page,
                spot = spot,
                pick = Pick.RIGHT,
                token = ++feedbackToken,
                wrongSpots = wrongs,
                rightSpots = if (before is FindRound) setOf(spot) else emptySet(),
            )
            Pick.SOMETHING_ELSE -> TapFeedback(
                page = before.page,
                spot = spot,
                pick = Pick.SOMETHING_ELSE,
                token = ++feedbackToken,
                wrongSpots = wrongs + spot,
            )
            Pick.NEITHER -> if (before is PairsRound && now is PairsRound && now.turned.size == 1) null else previous
        }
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

    fun askAgain() {
        val now = round ?: return
        sayOnly(listOfNotNull(now.asksAgain() ?: rounds.greeting(now.language)))
    }

    private fun sayOnly(clips: List<Clip>) = if (clips.isEmpty()) voice.stop() else voice.say(clips)

    fun leave() {
        voice.stop()
        feedback = null
        round = null
    }

    fun over() {
        feedback = null
        round = null
    }
}

private fun happeningFor(higher: Boolean, pick: Pick): Happening =
    if (higher) Happening.StopDone else PICK_HAPPENING[pick] ?: Happening.Touched

private val PICK_NOISE = mapOf(Pick.RIGHT to Noise.CHIME, Pick.SOMETHING_ELSE to Noise.NUDGE)
private val PICK_HAPPENING = mapOf(Pick.RIGHT to Happening.Right, Pick.SOMETHING_ELSE to Happening.SomethingElse)
private const val PAIRS_ON_A_LOW_SCREEN = 4
