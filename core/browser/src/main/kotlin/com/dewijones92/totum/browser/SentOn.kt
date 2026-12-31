package com.dewijones92.totum.browser

public class SentOn {
    private var to: PageAddress? = null
    private var again: PageAddress? = null
    private var hasBegun = false
    private var isSecond = false

    public var sending: Int = 0
        private set

    public val mayBeLost: Boolean get() = to != null && hasBegun && !isSecond

    public fun goes(address: PageAddress) {
        sending++
        isSecond = isAskedAgain(address)
        again = null
        to = address
        hasBegun = false
    }

    public fun begins(aPage: Boolean) {
        if (aPage) hasBegun = true else if (hasBegun) ends()
    }

    public fun ends() {
        to = null
    }

    public fun goesElsewhere() {
        ends()
        again = null
    }

    public fun asksAgain(lost: Int): PageAddress? {
        if (lost != sending || !mayBeLost) return null
        return to.also {
            again = it
            to = null
        }
    }

    public fun isAskedAgain(address: PageAddress): Boolean = again == address

    override fun toString(): String = "sent on $sending times"
}
