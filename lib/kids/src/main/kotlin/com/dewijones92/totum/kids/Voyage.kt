package com.dewijones92.totum.kids

import com.dewijones92.totum.kids.mango.Wardrobe
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.random.Random

public enum class Stop {
    PATCH,
    BAKERY,
    FLIGHT,
    PARTY,
    ;

    public val next: Stop? get() = entries.getOrNull(ordinal + 1)
    public val previous: Stop? get() = entries.getOrNull(ordinal - 1)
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
) {
    public fun open(stop: Stop): Boolean = stop <= train || stop in stickers

    public fun keeping(stop: Stop, luggage: Luggage): Voyage = when {
        stop <= train -> copy(luggage = luggage)
        stop == Stop.BAKERY -> copy(luggage = this.luggage.copy(cake = luggage.cake))
        else -> this
    }

    public fun finished(stop: Stop, luggage: Luggage, random: Random = Random): Voyage {
        val kept = keeping(stop, luggage)
        val next = stop.next
        return when {
            stop != train -> kept
            next != null -> kept.copy(train = next, stickers = stickers + stop, wardrobe = wardrobe.after(stop, ride))
            else -> kept.nextRide(random)
        }
    }

    private fun nextRide(random: Random) = Voyage(
        ride = ride + 1,
        stickers = stickers + Stop.PARTY,
        lastCake = luggage.cake,
        birthday = birthday,
        wardrobe = wardrobe.after(Stop.PARTY, ride),
        candles = CANDLES.filter { it != candles }.random(random),
    )

    public fun without(gone: Passenger.Own): Voyage = copy(
        luggage = luggage.copy(friends = luggage.friends - gone),
        birthday = birthday.takeIf { it != gone } ?: MANGO,
    )

    public companion object {
        public val MANGO: Passenger = Passenger.Ours("mango", WordId("mango"))
        public val CANDLES: IntRange = 1..5
        private const val FIRST_CANDLES = 3
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        public fun encode(voyage: Voyage): String = json.encodeToString(serializer(), voyage)

        public fun decode(text: String): Voyage = json.decodeFromString(serializer(), text)
    }
}
