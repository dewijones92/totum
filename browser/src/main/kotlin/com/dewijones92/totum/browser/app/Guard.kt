package com.dewijones92.totum.browser.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.browser.AdBlockerState
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Doorstep
import com.dewijones92.totum.browser.Happened
import com.dewijones92.totum.browser.PageAddress
import com.dewijones92.totum.browser.TabId
import com.dewijones92.totum.browser.WaitsForTheAdBlocker
import com.dewijones92.totum.common.Diag
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoWebExecutor
import java.net.InetAddress

internal class Guard(
    runtime: GeckoRuntime,
    load: (TabId, PageAddress) -> Unit,
    private val sessions: () -> List<GeckoSession>,
    onNewTab: () -> GeckoSession?,
    onCloseTab: (GeckoSession) -> Unit,
) {
    private val gate = WaitsForTheAdBlocker(load)
    private var blocker = AdBlockerState.STARTING
    private var wayHomeIsShut = false
    var looksUp: (String) -> GeckoResult<Array<InetAddress>> = GeckoWebExecutor(runtime)::resolve
    val doorstep = Doorstep()
    val ublock = UBlock(runtime, ::blockerIs, onNewTab, onCloseTab)

    var state by mutableStateOf(AdBlockerState.STARTING)
        private set
    var goesOnWithout by mutableStateOf(false)
        private set

    var wallFailed by mutableStateOf(false)
        private set

    val mayOpen: Boolean get() = gate.mayOpen

    fun start() {
        wallFailed = false
        settle(AdBlockerState.STARTING)
        Engine.shutTheWayHome(doorstep.stand()).whenDone(
            {
                wayHomeIsShut = true
                settle(blocker)
            },
            {
                Diag.warn("browser", "dewidebug the engine did not take the rule for the home network", it)
                wallFailed = true
                settle(blocker)
            },
        )
        ublock.start()
    }

    fun ask(tab: TabId, address: PageAddress) = gate.ask(tab, address)

    fun forget(tab: TabId) = gate.forget(tab)

    fun goOnWithout() {
        if (!wayHomeIsShut) return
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
        state = when {
            wallFailed -> AdBlockerState.FAILED
            next == AdBlockerState.READY && !wayHomeIsShut -> AdBlockerState.STARTING
            else -> next
        }
        gate.now(state)
        goesOnWithout = gate.goesOnWithout
    }
}
