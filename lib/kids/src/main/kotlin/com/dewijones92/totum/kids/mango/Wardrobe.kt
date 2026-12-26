package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Stop
import kotlinx.serialization.Serializable

public enum class Wears { ON_THE_HEAD, OVER_THE_EYES, IN_THE_HAND }

public enum class Treasure(public val wears: Wears, public val from: Stop, public val ride: Int) {
    DRIVERS_CAP(Wears.ON_THE_HEAD, Stop.PATCH, ride = 0),
    BAKERS_HAT(Wears.ON_THE_HEAD, Stop.BAKERY, ride = 0),
    GOGGLES(Wears.OVER_THE_EYES, Stop.FLIGHT, ride = 0),
    CROWN(Wears.ON_THE_HEAD, Stop.PARTY, ride = 0),
    STRAW_HAT(Wears.ON_THE_HEAD, Stop.PATCH, ride = 1),
    WOODEN_SPOON(Wears.IN_THE_HAND, Stop.BAKERY, ride = 1),
    SUNGLASSES(Wears.OVER_THE_EYES, Stop.FLIGHT, ride = 1),
    TINY_GUITAR(Wears.IN_THE_HAND, Stop.PARTY, ride = 1),
}

@Serializable
public data class Wardrobe(val box: Set<Treasure> = emptySet(), val worn: Set<Treasure> = emptySet()) {
    public fun wearing(where: Wears): Treasure? = worn.firstOrNull { it.wears == where }

    public fun wears(treasure: Treasure): Boolean = treasure in worn

    public fun after(stop: Stop, ride: Int): Wardrobe =
        Treasure.entries.filter { it.from == stop && it.ride <= ride && it !in box }.fold(this) { now, found ->
            now.copy(box = now.box + found).puts(found)
        }

    public fun touched(treasure: Treasure): Wardrobe = when (treasure) {
        !in box -> this
        in worn -> copy(worn = worn - treasure)
        else -> puts(treasure)
    }

    private fun puts(treasure: Treasure) =
        copy(worn = worn.filterTo(mutableSetOf()) { it.wears != treasure.wears } + treasure)
}
