package com.dewijones92.totum.kids

public class Keepsake internal constructor(
    public val drawn: String,
    public val word: WordId,
    internal val met: (Voyage) -> Boolean,
)

public object Album {
    public const val THE_CAKE: String = "cake"

    public fun page(chapter: Chapter): List<Keepsake> = when (chapter) {
        Chapter.BIRTHDAY -> birthday
        Chapter.VALLEY -> valley
        Chapter.HARBOUR -> harbour
    }

    public fun met(voyage: Voyage, chapter: Chapter): Set<Keepsake> =
        page(chapter).filterTo(mutableSetOf()) { it.met(voyage) }

    private fun at(stop: Stop, drawn: String, word: String = drawn) =
        Keepsake(drawn, WordId(word)) { stop in it.stickers }

    private val birthday: List<Keepsake> by lazy {
        val friends = (0 until PumpkinField.DIFFERENT_RIDES).flatMap { nth ->
            PumpkinField.visitors(nth).map { friend -> Keepsake(friend.drawn, friend.word) { it.patchesPlayed > nth } }
        }
        friends + listOf(
            at(Stop.PATCH, "pumpkin"),
            at(Stop.BAKERY, THE_CAKE),
            at(Stop.FLIGHT, "plane", word = "aeroplane"),
            at(Stop.FLIGHT, "🐳", word = "whale"),
            at(Stop.PARTY, "👵", word = "grandma"),
            at(Stop.PARTY, "👴", word = "grandad"),
        )
    }

    private val valley = listOf(
        at(Stop.DIG, "🦴", word = "bone"),
        at(Stop.DIG, "🌋", word = "volcano"),
        at(Stop.BONES, "🦕", word = "dinosaur"),
        at(Stop.FEED, "🦖", word = "dinosaur"),
        at(Stop.FEED, "🥕", word = "carrot"),
        at(Stop.FEED, "🍃", word = "leaf"),
        at(Stop.EGG, "🥚", word = "egg"),
        at(Stop.EGG, "🦆", word = "duck"),
    )

    private val harbour = listOf(
        at(Stop.BRIDGE, "bridge"),
        at(Stop.BRIDGE, "triangle"),
        at(Stop.BOATS, "⛵", word = "boat"),
        at(Stop.BOATS, "🐟", word = "fish"),
        at(Stop.WASH, "🧼", word = "soap"),
        at(Stop.WASH, "🚂", word = "train"),
        at(Stop.TOWER, "castle"),
        at(Stop.TOWER, "🚩", word = "flag"),
    )
}
