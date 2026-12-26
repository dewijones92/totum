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

    fun deal(bag: Bag, before: Int): Round
}

internal class Bag(val language: Language, val words: Set<Word>, val random: Random) {
    private val pictured = words.filter { it.set !in NEVER_PICTURED }

    val looks: Int get() = pictured.distinctBy(Word::looksLike).size

    fun pictures(): List<Picture> = pictured
        .map { word -> word to -ln(1 - random.nextDouble()) / if (word.set in FAVOURITES) FAVOURITE_WEIGHT else 1.0 }
        .sortedBy { (_, turn) -> turn }
        .map { (word, _) -> word }
        .distinctBy(Word::looksLike)
        .map { Picture(it, it.pictures.random(random)) }
}

public val FAVOURITES: Set<WordSet> = setOf(WordSet.ANIMALS, WordSet.VEHICLES, WordSet.DINOSAURS)
internal const val FEWEST_PICTURES = 2
private val NEVER_PICTURED = setOf(WordSet.NUMBERS, WordSet.GREETING, WordSet.JOURNEY)
private const val FAVOURITE_WEIGHT = 3.0
