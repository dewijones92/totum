package com.dewijones92.totum.kids

public fun Progress.played(round: Round, effort: Effort, day: Long): Progress {
    val news = effort.heard.count { !word(it).heard }
    return learnt(effort).ended(round, effort, news, day)
}

internal fun Progress.learnt(effort: Effort): Progress {
    val heard = effort.heard.fold(words) { all, clip -> all + (clip.key to word(clip).copy(heard = true)) }
    return copy(
        words = effort.answers.fold(heard) { all, answer ->
            all + (answer.clip.key to (all[answer.clip.key] ?: WordSoFar()).answered(answer.firstTry))
        },
    )
}

private fun Progress.ended(round: Round, effort: Effort, news: Int, day: Long): Progress {
    if (!round.finished || (effort.languages + round.language).size > 1) return this
    val skill = Skill.of(round.game, round.language)
    val before = level(skill)
    val played = before.copy(rounds = before.rounds + 1, day = day)
    val updated = with(skill, if (before.held) played else played.moved(round, effort, news)).did(round.game.act)
    val rung = Ladder.rung(round.game, before.step) ?: return updated
    val clean = if (effort.secondTries == 0 && round.isFullFor(rung)) cleanRounds + 1 else 0
    val withStreak = updated.copy(cleanRounds = clean)
    return withStreak.copy(rewards = Rewards.unlocked(withStreak, round.game))
}

private fun Level.moved(round: Round, effort: Effort, news: Int): Level {
    val rung = Ladder.rung(round.game, step) ?: return opened(easy + news)
    val inARow = if (rung.isEasy(effort) && round.isFullFor(rung)) easy + 1 else 0
    val shaky = if (rung.isShaky(effort)) stumbles + 1 else 0
    val flawless = rung.quick && rounds <= Ladder.QUICK_ROUNDS && effort.secondTries == 0 && inARow > 0
    return when {
        rung.isHard(effort, round.wagons) || shaky >= SHAKY_IN_A_ROW -> at(step.down())
        flawless || inARow >= rung.easyInARow -> at(step.up())
        else -> copy(easy = inARow, stumbles = shaky)
    }
}

private fun Level.opened(heard: Int): Level {
    val needed = Ladder.heardFirst(step)
    return if (needed != null && heard >= needed) at(step.up()) else copy(easy = heard)
}

private fun Round.isFullFor(rung: Rung): Boolean = when (this) {
    is ListenRound -> true
    is FindRound -> questions.all { it.choices(offered).size >= rung.sizes.first }
    is CountRound, is PairsRound -> wagons >= rung.sizes.first
}

private const val SHAKY_IN_A_ROW = 2
