package com.dewijones92.totum.browser.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.browser.AdBlockerState
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.TabId
import com.dewijones92.totum.browser.WaitsForTheAdBlocker
import com.dewijones92.totum.common.Diag
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession

internal class Guard(
    runtime: GeckoRuntime,
    load: (TabId, PageAddress) -> Unit,
    private val sessions: () -> List<GeckoSession>,
    onNewTab: () -> GeckoSession?,
) {
    private val gate = WaitsForTheAdBlocker(load)
    private var blocker = AdBlockerState.STARTING
    private var wayHomeIsShut = false
    val ublock = UBlock(runtime, ::blockerIs, onNewTab)

    var state by mutableStateOf(AdBlockerState.STARTING)
        private set
    var goesOnWithout by mutableStateOf(false)
        private set

    fun start() {
        settle(AdBlockerState.STARTING)
        Engine.shutTheWayHome().whenDone(
            {
                wayHomeIsShut = true
                settle(blocker)
            },
            {
                Diag.warn("browser", "dewidebug the engine did not take the rule for the home network", it)
                settle(AdBlockerState.FAILED)
            },
        )
        ublock.start()
    }

    fun ask(tab: TabId, address: PageAddress) = gate.ask(tab, address)

    fun forget(tab: TabId) = gate.forget(tab)

    fun goOnWithout() {
        BrowserLog.happened(Happened.WENT_ON_WITHOUT_AD_BLOCKER)
        gate.goOnWithout()
        goesOnWithout = gate.goesOnWithout
    }

    private fun blockerIs(next: AdBlockerState) {
        blocker = next
        when (next) {
            AdBlockerState.READY -> {
                BrowserLog.happened(Happened.AD_BLOCKER_READY)
                sessions().forEach(ublock::watch)
            }
            AdBlockerState.FAILED -> BrowserLog.happened(Happened.AD_BLOCKER_FAILED)
            AdBlockerState.STARTING -> Unit
        }
        settle(next)
    }

    private fun settle(next: AdBlockerState) {
        state = if (next == AdBlockerState.READY && !wayHomeIsShut) AdBlockerState.STARTING else next
        gate.now(state)
        goesOnWithout = gate.goesOnWithout
    }
}
