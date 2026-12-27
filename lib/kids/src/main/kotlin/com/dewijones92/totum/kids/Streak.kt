package com.dewijones92.totum.kids

import kotlinx.serialization.Serializable

@Serializable
public enum class Reward {
    STAR_TRAIL,
    FESTIVE_BUNTING,
    GOLDEN_WHEEL,
    RAINBOW_STEAM,
}

public data class RoundStreak(
    val current: Int = 0,
    val best: Int = 0,
    val broken: Boolean = false,
    val token: Int = 0,
) {
    public val glowing: Boolean get() = current >= GLOW_AT

    public fun after(before: Round, spot: Int, now: Round): RoundStreak = when (before) {
        is ListenRound -> afterListen(before, now)
        is FindRound -> afterFind(before, now)
        is CountRound -> afterCount(before, spot, now)
        is PairsRound -> afterPairs(before, now)
    }

    private fun afterListen(before: ListenRound, now: Round): RoundStreak =
        if (now is ListenRound && now.heard.size > before.heard.size) climbed() else this

    private fun afterFind(before: FindRound, now: Round): RoundStreak = when {
        now !is FindRound -> this
        now.found > before.found && !before.missed -> climbed()
        now.misses > before.misses -> stumbled()
        else -> this
    }

    private fun afterCount(before: CountRound, spot: Int, now: Round): RoundStreak = when {
        now !is CountRound -> this
        now.counted.size > before.counted.size -> climbed()
        spot in before.counted -> stumbled()
        else -> this
    }

    private fun afterPairs(before: PairsRound, now: Round): RoundStreak = when {
        now !is PairsRound -> this
        now.matched.size > before.matched.size -> climbed()
        now.turned.size == PAIR && before.turned.size == 1 -> stumbled()
        else -> this
    }

    private fun climbed(): RoundStreak {
        val next = current + 1
        return copy(current = next, best = maxOf(best, next), broken = false, token = token + 1)
    }

    private fun stumbled(): RoundStreak = copy(current = 0, broken = current > 0 || broken, token = token + 1)

    public companion object {
        public const val GLOW_AT: Int = 3
        public const val MOST_STARS: Int = 5
        private const val PAIR = 2
    }
}

public object Rewards {
    public const val STAR_TRAIL_ROUNDS: Int = 3
    public const val STAR_TRAIL_WITH_CLIMB: Int = 2
    public const val BUNTING_ROUNDS: Int = 4
    public const val GOLDEN_ROUNDS: Int = 6
    public const val RAINBOW_ROUNDS: Int = 8

    public fun unlocked(progress: Progress, game: Game): Set<Reward> {
        if (game == Game.LISTEN) return progress.rewards
        val highest = highestGradedStep(progress)
        return buildSet {
            addAll(progress.rewards)
            val clean = progress.cleanRounds
            if (clean >= STAR_TRAIL_ROUNDS || (clean >= STAR_TRAIL_WITH_CLIMB && highest >= Step.SECOND)) {
                add(Reward.STAR_TRAIL)
            }
            if (clean >= BUNTING_ROUNDS || highest >= Step.THIRD) add(Reward.FESTIVE_BUNTING)
            if (clean >= GOLDEN_ROUNDS || highest >= Step.FOURTH) add(Reward.GOLDEN_WHEEL)
            if (clean >= RAINBOW_ROUNDS || highest >= Step.FIFTH) add(Reward.RAINBOW_STEAM)
        }
    }

    private fun highestGradedStep(progress: Progress): Step =
        (Game.entries - Game.LISTEN)
            .flatMap { Skill.all(it) }
            .maxOfOrNull { progress.level(it).pennants }
            ?: Step.FIRST
}
