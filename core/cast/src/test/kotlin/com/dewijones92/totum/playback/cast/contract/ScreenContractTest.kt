package com.dewijones92.totum.playback.cast.contract

import com.dewijones92.totum.playback.cast.ScreenHost
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.ScreenListeners
import com.dewijones92.totum.playback.cast.ScreenWords
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.ScreenControl
import com.dewijones92.totum.playback.cast.control.WhyItFailed

class ScreenContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = ScreenControl::class.java

    override fun newBench(): CastBench {
        var now = 1_000L
        val clock = { now }
        val link = ScreenLink(null, { ByteArray(0) }, clock, pollWaitMs = 0, host = ScreenHost.PI)
        val words = ScreenWords(closed = "it was closed", silent = "it stopped answering")
        val listeners = ScreenListeners(link, TAG, words, clock)
        link.onReport = listeners::report
        val control = ScreenControl(ScreenBench.ID, link, listeners, TAG, clock, wordsFor = { WhyItFailed(it) })
        return ScreenBench(link, control.listening(), listeners::sweep) { now += it }
    }

    private companion object {
        const val TAG = "a-screen"
    }
}
