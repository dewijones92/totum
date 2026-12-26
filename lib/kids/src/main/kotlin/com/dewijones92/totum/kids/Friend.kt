package com.dewijones92.totum.kids

public data class Friend(val drawn: String, val says: Clip)

public const val MOST_FRIENDS: Int = 6

public fun List<Friend>.joinedBy(arrived: List<Friend>, room: Int = MOST_FRIENDS): List<Friend> =
    (arrived + filter { before -> arrived.none { it.drawn == before.drawn } }).take(room.coerceIn(0, MOST_FRIENDS))
