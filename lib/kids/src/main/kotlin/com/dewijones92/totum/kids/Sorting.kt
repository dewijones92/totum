package com.dewijones92.totum.kids

import kotlin.random.Random

public data class Piece(val kind: Int, val goesTo: Int? = kind)

public data class Sorting(
    val pieces: List<Piece>,
    val inOrder: Boolean = false,
    val slots: List<Int> = pieces.indices.toList(),
    val placed: Set<Int> = emptySet(),
) {
    public val places: List<Int> get() = pieces.mapNotNull(Piece::goesTo).distinct().sorted()
    public val open: Set<Int>
        get() = pieces.indices.filter { it !in placed }.mapNotNullTo(mutableSetOf()) { pieces[it].goesTo }
    public val asked: Int? get() = pieces.indices.firstOrNull { it !in placed && pieces[it].goesTo != null }
    public val done: Boolean get() = asked == null

    public fun fits(nth: Int, place: Int): Boolean =
        nth !in placed && pieces[nth].goesTo == place && (!inOrder || nth == asked)

    public fun put(nth: Int, place: Int): Sorting = if (fits(nth, place)) copy(placed = placed + nth) else this

    public fun mixed(random: Random): Sorting {
        val asTheyAre = pieces.indices.toList()
        return copy(slots = generateSequence { asTheyAre.shuffled(random) }.first { it != asTheyAre || it.size < 2 })
    }
}

public data class Rubbing(val rubbed: List<Float>, val enough: Float) {
    public constructor(many: Int, enough: Float) : this(List(many) { 0f }, enough)

    public val clean: Set<Int> get() = rubbed.indices.filterTo(mutableSetOf()) { rubbed[it] >= enough }
    public val asked: Int? get() = rubbed.indices.firstOrNull { rubbed[it] < enough }
    public val done: Boolean get() = asked == null

    public fun share(nth: Int): Float = (rubbed[nth] / enough).coerceIn(0f, 1f)

    public fun rub(nth: Int, by: Float): Rubbing {
        if (rubbed[nth] >= enough) return this
        return copy(rubbed = rubbed.mapIndexed { at, now -> if (at == nth) now + by else now })
    }

    public fun allOf(nth: Int): Rubbing = rub(nth, enough)
}
