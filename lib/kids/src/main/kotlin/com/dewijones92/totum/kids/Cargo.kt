package com.dewijones92.totum.kids

public val Stop.made: String
    @Suppress("CyclomaticComplexMethod")
    get() = when (this) {
        Stop.PATCH -> "pumpkin"
        Stop.BAKERY -> "🎂"
        Stop.FLIGHT -> "plane"
        Stop.PARTY -> "🎁"
        Stop.DIG -> "🦴"
        Stop.BONES -> "🦕"
        Stop.FEED -> "🥕"
        Stop.EGG -> "🥚"
        Stop.BRIDGE -> "⚓"
        Stop.BOATS -> "⛵"
        Stop.WASH -> "🧽"
        Stop.TOWER -> "castle"
        Stop.PIANO -> "🎹"
        Stop.GUITAR -> "🎸"
        Stop.ECHO -> "🥁"
        Stop.SOUNDS -> "🔔"
        Stop.WHALES -> "🐳"
        Stop.TRACE -> "🐚"
        Stop.RINGS, Stop.STARS -> "⭐"
        Stop.STALL -> "🍎"
        Stop.LANTERNS -> "🏮"
        Stop.PAINTS -> "🟣"
        Stop.FEELINGS -> "🧸"
        Stop.RAINBOW -> "🌈"
        Stop.FIREWORKS -> "🎆"
    }

public class Cargo(ride: Ride, voyage: Voyage) {
    private val friend = ride.meets.indexOfFirst { it.what == OnTheWay.HALT }
    private val whose = ride.meets.getOrNull(friend)?.who
    private val made = Stop.entries.filter { it in voyage.stickers && it < ride.to }.map(Stop::made).distinct()

    public fun aboard(met: Int): List<String?> {
        val guest = whose?.let { listOf(it.drawn.takeIf { met > friend }) }.orEmpty()
        return listOf(null) + guest + made.takeLast(WAGONS - 1 - guest.size)
    }

    public companion object {
        public const val MANGO: Int = 0
        public const val GUEST: Int = 1
        private const val WAGONS = 4
    }
}
