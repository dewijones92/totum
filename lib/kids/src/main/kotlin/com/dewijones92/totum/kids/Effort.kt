package com.dewijones92.totum.kids

public data class Answer(val clip: Clip, val firstTry: Boolean)

public data class Effort(
    val secondTries: Int = 0,
    val answers: List<Answer> = emptyList(),
    val heard: Set<Clip> = emptySet(),
    val languages: Set<Language> = emptySet(),
    val streak: RoundStreak = RoundStreak(),
    private val seen: Set<Int> = emptySet(),
) {
    public fun after(before: Round, spot: Int, now: Round): Effort {
        val here = copy(languages = languages + before.language, streak = streak.after(before, spot, now))
        return when (before) {
            is ListenRound -> here.heard(before, spot)
            is FindRound -> here.looked(before, now)
            is CountRound -> if (spot in before.counted) here.copy(secondTries = secondTries + 1) else here
            is PairsRound -> here.turned(before, spot)
        }
    }

    private fun heard(round: ListenRound, spot: Int): Effort {
        val picture = round.pictures.getOrNull(spot) ?: return this
        return copy(heard = heard + picture.word.clip(round.language))
    }

    private fun looked(before: FindRound, now: Round): Effort {
        val asked = before.question ?: return this
        return when {
            now !is FindRound -> this
            now.found > before.found -> copy(answers = answers + Answer(asked, firstTry = !before.missed))
            now.missed && !before.missed -> copy(secondTries = secondTries + 1)
            else -> this
        }
    }

    private fun turned(round: PairsRound, spot: Int): Effort {
        if (spot !in round.cards.indices || round.faceUp(spot)) return this
        val first = round.turned.singleOrNull()
        val forgot = first != null && round.partnerOf(first).let { it != spot && it in seen }
        return copy(secondTries = if (forgot) secondTries + 1 else secondTries, seen = seen + spot)
    }
}
