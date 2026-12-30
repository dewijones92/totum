package com.dewijones92.totum.kids

import com.dewijones92.totum.kids.mango.Wardrobe
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.random.Random

public enum class Chapter {
    BIRTHDAY,
    VALLEY,
    HARBOUR,
    MEADOW,
    SEA,
    MARKET,
    FESTIVAL,
    ;

    public val stops: List<Stop> get() = Stop.entries.filter { it.chapter == this }
}

public enum class Stop(public val chapter: Chapter) {
    PATCH(Chapter.BIRTHDAY),
    BAKERY(Chapter.BIRTHDAY),
    FLIGHT(Chapter.BIRTHDAY),
    PARTY(Chapter.BIRTHDAY),
    DIG(Chapter.VALLEY),
    BONES(Chapter.VALLEY),
    FEED(Chapter.VALLEY),
    EGG(Chapter.VALLEY),
    BRIDGE(Chapter.HARBOUR),
    BOATS(Chapter.HARBOUR),
    WASH(Chapter.HARBOUR),
    TOWER(Chapter.HARBOUR),
    PIANO(Chapter.MEADOW),
    GUITAR(Chapter.MEADOW),
    ECHO(Chapter.MEADOW),
    SOUNDS(Chapter.MEADOW),
    WHALES(Chapter.SEA),
    TRACE(Chapter.SEA),
    RINGS(Chapter.SEA),
    STARS(Chapter.SEA),
    STALL(Chapter.MARKET),
    LANTERNS(Chapter.MARKET),
    PAINTS(Chapter.MARKET),
    FEELINGS(Chapter.MARKET),
    RAINBOW(Chapter.FESTIVAL),
    FIREWORKS(Chapter.FESTIVAL),
    ;

    public val next: Stop? get() = entries.getOrNull(ordinal + 1)
    public val previous: Stop? get() = entries.getOrNull(ordinal - 1)
    public val beginsItsChapter: Boolean get() = previous?.chapter != chapter
    public val endsItsChapter: Boolean get() = next?.chapter != chapter
}

@Serializable
public sealed interface Passenger {
    @Serializable
    public data class Ours(val drawn: String, val word: WordId) : Passenger

    @Serializable
    public data class Own(val number: Int) : Passenger
}

@Serializable
public data class Luggage(val friends: List<Passenger> = emptyList(), val cake: Cake = Cake())

@Serializable
public data class Voyage(
    val ride: Int = 0,
    val train: Stop = Stop.PATCH,
    val luggage: Luggage = Luggage(),
    val stickers: Set<Stop> = emptySet(),
    val lastCake: Cake? = null,
    val birthday: Passenger = MANGO,
    val candles: Int = FIRST_CANDLES,
    val wardrobe: Wardrobe = Wardrobe(),
    val lesson: Lesson? = Lesson.FLOWERS,
    val told: Set<Chapter> = emptySet(),
    val patches: Int? = null,
    val placed: Boolean = false,
    val melody: List<Int> = emptyList(),
    val rides: Int = 0,
) {
    public val patchesPlayed: Int
        get() = patches ?: if (train > Stop.PATCH && Stop.PATCH in stickers) ride + 1 else ride

    public val ownTune: List<Int> get() = melody.ifEmpty { A_TUNE }

    public val rainbow: List<Float>
        get() = List(COLOURS) { nth -> Chapter.entries.getOrNull(nth)?.let(::coloured) ?: 0f }

    public val starred: List<Float>
        get() = Chapter.entries.take(COLOURS).map { chapter ->
            val stops = chapter.stops
            if (ride == 0) 0f else stops.count { it < train } / stops.size.toFloat()
        }

    public fun coloured(chapter: Chapter): Float {
        val made = chapter.stops.let { stops -> stops.count { it in stickers } / stops.size.toFloat() }
        val begun = if (lesson == null && chapter == Chapter.entries.first()) FIRST_DROPS else 0f
        return maxOf(made, begun)
    }

    public fun learnt(done: Lesson): Voyage = if (done == lesson) copy(lesson = done.next) else this

    public fun beginsAt(stop: Stop): Boolean =
        stop == train && stop.beginsItsChapter && stop.chapter !in told

    public fun toldOf(chapter: Chapter): Voyage = copy(told = told + chapter)

    public fun openedAt(stop: Stop): Voyage =
        copy(train = stop, told = told - stop.chapter, lesson = null, patches = patchesPlayed, placed = true)

    public fun reached(chapter: Chapter): Boolean = chapter.stops.any(::open)

    internal fun goingOn(): Voyage = if (ride > 0 && Stop.entries.last() !in stickers) {
        copy(ride = 0, patches = patchesPlayed).toTheNextWorld()
    } else {
        toTheNextWorld()
    }

    private fun toTheNextWorld(): Voyage {
        val next = Chapter.entries.firstOrNull { coloured(it) < 1f } ?: return this
        val waits = train.beginsItsChapter && coloured(train.chapter) == 1f
        return if (waits && !placed) copy(train = next.stops.first(), patches = patchesPlayed) else this
    }

    public fun setsOff(): Voyage = copy(rides = rides + 1)

    public fun open(stop: Stop): Boolean = stop <= train || stop in stickers

    public fun keeping(stop: Stop, luggage: Luggage): Voyage = when {
        stop <= train -> copy(luggage = luggage)
        stop == Stop.BAKERY -> copy(luggage = this.luggage.copy(cake = luggage.cake))
        else -> this
    }

    public fun finished(stop: Stop, luggage: Luggage, random: Random = Random): Voyage {
        val played = if (stop == Stop.PATCH) copy(patches = patchesPlayed + 1) else this
        val kept = played.keeping(stop, luggage)
        if (stop != train) return kept
        val next = stop.next
        val done = kept.copy(stickers = stickers + stop, wardrobe = wardrobe.after(stop), placed = false)
        val over = if (stop == Stop.PARTY) done.copy(lastCake = done.luggage.cake, luggage = Luggage()) else done
        return if (next == null) over.nextRide(random) else over.copy(train = next)
    }

    private fun nextRide(random: Random) = copy(
        ride = ride + 1,
        train = Stop.entries.first(),
        luggage = Luggage(),
        told = emptySet(),
        patches = patchesPlayed,
        candles = CANDLES.filter { it != candles }.random(random),
    )

    public fun without(gone: Passenger.Own): Voyage = copy(
        luggage = luggage.copy(friends = luggage.friends - gone),
        birthday = birthday.takeIf { it != gone } ?: MANGO,
    )

    public companion object {
        public val MANGO: Passenger = Passenger.Ours("mango", WordId("mango"))
        public val CANDLES: IntRange = 1..5
        public const val COLOURS: Int = 6
        private val A_TUNE = listOf(0, 2, 4, 2, 0)
        private const val FIRST_CANDLES = 3
        internal const val FIRST_DROPS = 0.2f
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        public fun encode(voyage: Voyage): String = json.encodeToString(serializer(), voyage)

        public fun decode(text: String): Voyage = json.decodeFromString(serializer(), text).goingOn()
    }
}
