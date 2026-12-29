package com.dewijones92.totum.browser

public enum class AdBlockerState { STARTING, READY, FAILED }

public class WaitsForTheAdBlocker(private val open: (TabId, PageAddress) -> Unit) {
    private val waiting = LinkedHashMap<TabId, PageAddress>()

    public var state: AdBlockerState = AdBlockerState.STARTING
        private set

    public var goesOnWithout: Boolean = false
        private set

    public val waits: Int get() = waiting.size

    private val mayOpen: Boolean get() = state == AdBlockerState.READY || goesOnWithout

    public fun ask(tab: TabId, page: PageAddress) {
        if (mayOpen) open(tab, page) else waiting[tab] = page
    }

    public fun forget(tab: TabId) {
        waiting -= tab
    }

    public fun now(next: AdBlockerState) {
        state = next
        if (next == AdBlockerState.READY) goesOnWithout = false
        letThemOpen()
    }

    public fun goOnWithout() {
        goesOnWithout = true
        letThemOpen()
    }

    private fun letThemOpen() {
        if (!mayOpen) return
        val pages = waiting.toMap()
        waiting.clear()
        pages.forEach(open)
    }
}
