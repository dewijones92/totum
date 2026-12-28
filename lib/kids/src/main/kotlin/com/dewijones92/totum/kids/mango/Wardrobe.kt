package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Stop
import kotlinx.serialization.Serializable

public enum class Wears { ON_THE_HEAD, OVER_THE_EYES, IN_THE_HAND }

public enum class Treasure(public val wears: Wears, public val from: Stop) {
    DRIVERS_CAP(Wears.ON_THE_HEAD, Stop.PATCH),
    BAKERS_HAT(Wears.ON_THE_HEAD, Stop.BAKERY),
    GOGGLES(Wears.OVER_THE_EYES, Stop.FLIGHT),
    CROWN(Wears.ON_THE_HEAD, Stop.PARTY),
    STRAW_HAT(Wears.ON_THE_HEAD, Stop.DIG),
    WOODEN_SPOON(Wears.IN_THE_HAND, Stop.FEED),
    SUNGLASSES(Wears.OVER_THE_EYES, Stop.BOATS),
    TINY_GUITAR(Wears.IN_THE_HAND, Stop.GUITAR),
}

@Serializable
public data class Wardrobe(val box: Set<Treasure> = emptySet(), val worn: Set<Treasure> = emptySet()) {
    public fun wearing(where: Wears): Treasure? = worn.firstOrNull { it.wears == where }

    public fun wears(treasure: Treasure): Boolean = treasure in worn

    public fun after(stop: Stop): Wardrobe =
        Treasure.entries.filter { it.from == stop && it !in box }.fold(this) { now, found ->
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
