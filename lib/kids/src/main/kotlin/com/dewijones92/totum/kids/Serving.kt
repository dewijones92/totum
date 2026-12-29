package com.dewijones92.totum.kids

public data class Order(val count: Int, val kind: Int? = null)

public data class Serving(val orders: List<Order>, val nth: Int = 0, val given: Int = 0) {
    public val asked: Order? get() = orders.getOrNull(nth)
    public val done: Boolean get() = asked == null

    public fun fits(kind: Int): Boolean = asked?.let { it.kind == null || it.kind == kind } ?: false

    public fun give(kind: Int): Serving = when {
        !fits(kind) -> this
        given + 1 == asked?.count -> copy(nth = nth + 1, given = 0)
        else -> copy(given = given + 1)
    }
}
