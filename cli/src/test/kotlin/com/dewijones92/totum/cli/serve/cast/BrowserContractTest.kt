package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.playback.cast.contract.CastBench
import com.dewijones92.totum.playback.cast.contract.CastControlContract
import com.dewijones92.totum.playback.cast.contract.ScreenBench
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.PageFailure

class BrowserContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = BrowserControl::class.java

    override fun newBench(): CastBench {
        var now = 1_000L
        val page = "<html data-host=\"phone\"></html>".toByteArray()
        val screens = BrowserScreens({ page }, { now }, pollWaitMs = 0)
        val control = BrowserControl(ScreenBench.ID, screens) { now }
        val refusal = PageFailure(PageFailure.Kind.FORMAT).onTheWire()
        return ScreenBench(screens.link, control, screens::sweep, refusal) { now += it }
    }
}
