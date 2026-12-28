package com.dewijones92.totum.kids

public class Keepsake internal constructor(
    public val drawn: String,
    public val word: WordId,
    internal val met: (Voyage) -> Boolean,
)

public object Album {
    public const val THE_CAKE: String = "cake"
    public const val THE_MELODY: String = "🎵"

    public fun page(chapter: Chapter): List<Keepsake> = when (chapter) {
        Chapter.BIRTHDAY -> birthday
        Chapter.VALLEY -> valley
        Chapter.HARBOUR -> harbour
        Chapter.MEADOW -> meadow
        Chapter.SEA -> sea
        Chapter.MARKET -> market
        Chapter.FESTIVAL -> festival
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

    private val meadow = listOf(
        at(Stop.PIANO, "🎹", word = "piano"),
        at(Stop.PIANO, THE_MELODY, word = "music"),
        at(Stop.GUITAR, "🎸", word = "guitar"),
        at(Stop.GUITAR, "🐰", word = "rabbit"),
        at(Stop.ECHO, "🥁", word = "drum"),
        at(Stop.ECHO, "🐸", word = "frog"),
        at(Stop.SOUNDS, "🔔", word = "bell"),
        at(Stop.SOUNDS, "🦋", word = "butterfly"),
    )

    private val sea = listOf(
        at(Stop.WHALES, "🐳", word = "whale"),
        at(Stop.WHALES, "🐟", word = "fish"),
        at(Stop.TRACE, "⛵", word = "boat"),
        at(Stop.TRACE, "🐚", word = "shell"),
        at(Stop.RINGS, "plane", word = "aeroplane"),
        at(Stop.RINGS, "🐦", word = "bird"),
        at(Stop.STARS, "⭐", word = "star"),
        at(Stop.STARS, "🚀", word = "rocket"),
    )

    private val market = listOf(
        at(Stop.STALL, "🍎", word = "apple"),
        at(Stop.STALL, "🍌", word = "banana"),
        at(Stop.LANTERNS, "🏮", word = "lantern"),
        at(Stop.LANTERNS, "🌙", word = "moon"),
        at(Stop.PAINTS, "🟣", word = "purple"),
        at(Stop.PAINTS, "🟠", word = "orange"),
        at(Stop.FEELINGS, "😀", word = "happy"),
        at(Stop.FEELINGS, "😴", word = "sleepy"),
    )

    private val festival = listOf(
        at(Stop.RAINBOW, "🌈", word = "rainbow"),
        at(Stop.RAINBOW, "🚂", word = "train"),
        at(Stop.RAINBOW, "🦕", word = "dinosaur"),
        at(Stop.RAINBOW, "castle"),
        at(Stop.FIREWORKS, THE_CAKE),
        at(Stop.FIREWORKS, THE_MELODY, word = "music"),
        at(Stop.FIREWORKS, "🏮", word = "lantern"),
        at(Stop.FIREWORKS, "❤️", word = "heart"),
    )
}
