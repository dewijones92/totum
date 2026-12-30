package com.dewijones92.totum.browser

public class StandingOnTheDoorstep {
    private val given = mutableListOf<PageAddress>()
    private var awaited: Int? = null
    private var number: Int? = null
    private var placeInTheHistory: Int? = null

    public var isBack: Boolean = false
        private set

    public val isThere: Boolean get() = number != null

    public val standsFor: PageAddress? get() = pageOf(number)

    public fun numberFor(address: PageAddress): Int {
        given += address
        number = null
        isBack = false
        return given.size.also { awaited = it }
    }

    public fun waitsFor(asked: Int?): Boolean = asked != null && asked == awaited

    public fun hasAPlaceFor(address: PageAddress): Boolean = pageOf(placeInTheHistory) == address

    public fun arrivesAt(place: Int) {
        isBack = place != number && place != awaited
        number = place
        placeInTheHistory = place
        awaited = null
    }

    public fun takesUp(address: PageAddress): Boolean = (isBack && standsFor == address).also { if (it) isBack = false }

    public fun leaves(forAPage: Boolean) {
        number = null
        isBack = false
        if (forAPage) placeInTheHistory = null
    }

    public fun goesElsewhere() {
        awaited = null
        leaves(forAPage = true)
    }

    private fun pageOf(place: Int?): PageAddress? = place?.let { given.getOrNull(it - 1) }

    override fun toString(): String = "on the doorstep: $isThere"
}
