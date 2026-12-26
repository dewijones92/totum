package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.playback.cast.contract.CastBench
import com.dewijones92.totum.playback.cast.contract.CastControlContract
import com.dewijones92.totum.playback.cast.contract.CastPromise
import com.dewijones92.totum.playback.cast.contract.ScreenBench
import com.dewijones92.totum.playback.cast.control.CastControl

class BrowserContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = BrowserControl::class.java
    override val gaps = mapOf(
        CastPromise.A_FAILURE_IS_TOLD to "what the page says went wrong is written to the log and nowhere else",
    )

    override fun newBench(): CastBench {
        var now = 1_000L
        val page = "<html data-host=\"phone\"></html>".toByteArray()
        val screens = BrowserScreens({ page }, { now }, pollWaitMs = 0)
        return ScreenBench(screens.link, BrowserControl(ScreenBench.ID, screens) { now }, screens::sweep) { now += it }
    }
}
