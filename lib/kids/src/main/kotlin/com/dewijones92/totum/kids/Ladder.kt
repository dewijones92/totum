package com.dewijones92.totum.kids

public enum class Step {
    FIRST,
    SECOND,
    THIRD,
    FOURTH,
    FIFTH,
    SIXTH,
    ;

    public fun up(): Step = entries.getOrElse(ordinal + 1) { this }

    public fun down(): Step = entries.getOrElse(ordinal - 1) { this }
}

public data class Rung(
    val sizes: IntRange,
    val secondTries: Int,
    val easyInARow: Int,
    val quick: Boolean,
    val alike: Boolean = false,
    val grouped: Boolean = false,
) {
    public fun isEasy(effort: Effort): Boolean = effort.secondTries <= secondTries

    public fun isHard(effort: Effort, of: Int): Boolean = effort.secondTries * 2 > of

    public fun isShaky(effort: Effort): Boolean = effort.secondTries > secondTries
}

public object Ladder {
    public const val QUICK_ROUNDS: Int = 6

    private val find = mapOf(
        Step.FIRST to Rung(sizes = 2..2, secondTries = 1, easyInARow = 2, quick = true),
        Step.SECOND to Rung(sizes = 3..3, secondTries = 1, easyInARow = 2, quick = true),
        Step.THIRD to Rung(sizes = 4..4, secondTries = 1, easyInARow = 2, quick = true),
        Step.FOURTH to Rung(sizes = 4..4, secondTries = 1, easyInARow = 2, quick = true, alike = true),
        Step.FIFTH to Rung(sizes = 5..5, secondTries = 1, easyInARow = 2, quick = true, alike = true),
        Step.SIXTH to Rung(sizes = 6..6, secondTries = 1, easyInARow = 2, quick = true, alike = true),
    )

    private val count = mapOf(
        Step.FIRST to Rung(sizes = 3..3, secondTries = 0, easyInARow = 2, quick = false),
        Step.SECOND to Rung(sizes = 3..5, secondTries = 0, easyInARow = 2, quick = false),
        Step.THIRD to Rung(sizes = 4..7, secondTries = 1, easyInARow = 2, quick = true),
        Step.FOURTH to Rung(sizes = 5..10, secondTries = 1, easyInARow = 2, quick = true),
        Step.FIFTH to Rung(sizes = 4..8, secondTries = 1, easyInARow = 2, quick = true, grouped = true),
        Step.SIXTH to Rung(sizes = 6..10, secondTries = 1, easyInARow = 2, quick = true, grouped = true),
    )

    private val pairs = mapOf(
        Step.FIRST to Rung(sizes = 2..2, secondTries = 0, easyInARow = 3, quick = false),
        Step.SECOND to Rung(sizes = 3..3, secondTries = 0, easyInARow = 2, quick = false),
        Step.THIRD to Rung(sizes = 4..4, secondTries = 1, easyInARow = 2, quick = false),
        Step.FOURTH to Rung(sizes = 5..5, secondTries = 1, easyInARow = 2, quick = false),
        Step.FIFTH to Rung(sizes = 6..6, secondTries = 1, easyInARow = 2, quick = false),
        Step.SIXTH to Rung(sizes = 6..6, secondTries = 1, easyInARow = 2, quick = false, alike = true),
    )

    private val newWords = mapOf(
        Step.FIRST to 2,
        Step.SECOND to 3,
        Step.THIRD to 4,
        Step.FOURTH to 5,
        Step.FIFTH to 6,
        Step.SIXTH to 6,
    )

    private val heardFirst = mapOf(
        Step.FIRST to 8,
        Step.SECOND to 10,
        Step.THIRD to 10,
        Step.FOURTH to 10,
        Step.FIFTH to 12,
    )

    public fun rung(game: Game, step: Step): Rung? = when (game) {
        Game.LISTEN -> null
        Game.FIND -> find.getValue(step)
        Game.COUNT -> count.getValue(step)
        Game.PAIRS -> pairs.getValue(step)
    }

    internal fun pairs(step: Step): Int = pairs.getValue(step).sizes.first

    public fun newWords(step: Step): Int = newWords.getValue(step)

    public fun heardFirst(step: Step): Int? = heardFirst[step]
}
