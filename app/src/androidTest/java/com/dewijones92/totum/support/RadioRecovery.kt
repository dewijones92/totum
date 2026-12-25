package com.dewijones92.totum.support

class RadioRecovery(
    private val enable: () -> Unit,
    private val disable: () -> Unit,
    private val hasNetwork: () -> Boolean,
    private val pause: (Long) -> Unit,
    private val log: (String) -> Unit,
    private val attempts: Int = ATTEMPTS,
) {

    private var gaveUp = false

    /**
     * Whether there is a network, waiting for it. Once every attempt has failed, later calls look once and do not wait:
     * on 2026-12-24 an emulator that never had one kept 12 tests waiting, 23 minutes between them.
     */
    fun bringBack(): Boolean {
        if (gaveUp) {
            enable()
            gaveUp = !hasNetwork()
            log(if (gaveUp) "no network, as before: not waiting again" else "network back by itself")
            return !gaveUp
        }
        repeat(attempts) { attempt ->
            enable()
            if (waitForNetwork()) {
                log("network back after attempt ${attempt + 1} of $attempts")
                return true
            }
            log("attempt ${attempt + 1} of $attempts: no network within ${WAIT_MS}ms of switching the radios on")
            if (attempt + 1 < attempts) {
                disable()
                pause(CYCLE_PAUSE_MS)
            }
        }
        gaveUp = true
        return false
    }

    /**
     * Call before switching the radios off on purpose. A network that is working by then came back late, after
     * [bringBack] had given up, so the next [bringBack] has to wait for it as usual: it needs seconds to return.
     */
    fun noticeNetwork() {
        if (gaveUp && hasNetwork()) {
            gaveUp = false
            log("network back by itself, later than it was waited for")
        }
    }

    private fun waitForNetwork(): Boolean {
        var waited = 0L
        while (waited < WAIT_MS) {
            if (hasNetwork()) return true
            pause(POLL_MS)
            waited += POLL_MS
        }
        return hasNetwork()
    }

    companion object {
        const val ATTEMPTS = 3
        const val WAIT_MS = 25_000L
        const val CYCLE_PAUSE_MS = 4_000L
        const val POLL_MS = 200L
    }
}
