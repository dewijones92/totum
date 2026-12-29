package com.dewijones92.totum.clock

internal const val MINUTE = TimerLengths.MINUTE_MS

internal class FakeClockPorts : ClockPorts {
    var elapsedMs = MINUTE
    var lookAt: Long? = null
    var scene: ClockScene? = null
    var soundIsAllowed = true
    val heard = mutableListOf<String>()

    fun later(ms: Long) {
        elapsedMs += ms
    }

    override fun now() = Reading(boot = 3, elapsedMs, wallMs = NOON + elapsedMs)

    override fun lookAgainAt(elapsedMs: Long?) {
        lookAt = elapsedMs
    }

    override fun show(scene: ClockScene) {
        this.scene = scene
    }

    override fun sound(): Boolean {
        heard += "sound"
        return soundIsAllowed
    }

    override fun hush() {
        heard += "hush"
    }

    private companion object {
        const val NOON = 1_800_000_000_000L
    }
}
