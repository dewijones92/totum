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
    }

    public fun met(voyage: Voyage, chapter: Chapter): Set<Keepsake> =
        page(chapter).filterTo(mutableSetOf()) { it.met(voyage) }

    private fun at(stop: Stop, drawn: String, word: String = drawn) =
        Keepsake(drawn, WordId(word)) { stop in it.stickers }

    private val birthday: List<Keepsake> by lazy {
        val friends = (0 until PumpkinField.DIFFERENT_RIDES).flatMap { ride ->
            PumpkinField.visitors(ride).map { friend -> Keepsake(friend.drawn, friend.word) { it.hasMet(ride) } }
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

    private fun Voyage.hasMet(visitorsOf: Int): Boolean {
        val rides = if (train > Stop.PATCH && Stop.PATCH in stickers) ride + 1 else ride
        return rides > visitorsOf
    }
}
