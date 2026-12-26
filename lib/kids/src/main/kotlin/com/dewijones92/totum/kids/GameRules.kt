package com.dewijones92.totum.kids

import kotlin.math.ln
import kotlin.random.Random

public enum class Game(internal val rules: GameRules) {
    LISTEN(ListenRules),
    FIND(FindRules),
    COUNT(CountRules),
    PAIRS(PairsRules),
}

internal interface GameRules {
    fun possible(bag: Bag): Boolean

    fun deal(bag: Bag, step: Step): Round
}

internal class Bag(
    val language: Language,
    val words: Set<Word>,
    val random: Random,
    private val turns: Turns = Turns(),
) {
    private val pictured = words.filter { it.set !in NEVER_PICTURED }

    fun isNew(word: Word): Boolean = turns.isNew(word, language)

    val looks: Int get() = pictured.distinctBy(Word::looksLike).size

    fun pictures(): List<Picture> = pictured
        .map { word -> word to -ln(1 - random.nextDouble()) / turns.weight(word, language) }
        .sortedBy { (_, turn) -> turn }
        .map { (word, _) -> word }
        .distinctBy(Word::looksLike)
        .map { Picture(it, it.pictures.random(random)) }
}

internal class Turns(
    private val practised: Set<String> = emptySet(),
    private val progress: () -> Progress = ::Progress,
) {
    fun isNew(word: Word, language: Language): Boolean = !progress().word(word.clip(language)).heard

    fun weight(word: Word, language: Language): Double {
        val clip = word.clip(language)
        val liked = if (word.set in FAVOURITES) FAVOURITE_WEIGHT else 1.0
        return when {
            clip.key in practised -> liked * PRACTISED_WEIGHT
            progress().word(clip).again -> liked * AGAIN_WEIGHT
            else -> liked
        }
    }
}

public val FAVOURITES: Set<WordSet> = setOf(WordSet.ANIMALS, WordSet.VEHICLES, WordSet.DINOSAURS)
internal const val FEWEST_PICTURES = 2
private val NEVER_PICTURED = setOf(WordSet.NUMBERS, WordSet.GREETING, WordSet.JOURNEY)
private const val FAVOURITE_WEIGHT = 3.0
private const val PRACTISED_WEIGHT = 6.0
private const val AGAIN_WEIGHT = 2.0
