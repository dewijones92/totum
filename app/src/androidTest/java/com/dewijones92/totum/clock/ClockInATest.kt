package com.dewijones92.totum.clock

import com.dewijones92.totum.ui.common.Padlock

internal class ClockInATest(memory: ClockMemory = ClockMemory(), locked: Boolean = false) : ClockPorts {
    @Volatile
    var elapsedMs = START_MS
    var hushed = 0
        private set

    private val start = Reading(BOOT, START_MS, TEN_PAST_TEN + START_MS)
    val padlock = Padlock("test", kept = locked) {}
    val clock = ClockController(InMemoryClockStore(memory), this, padlock)

    override fun now() = start.copy(elapsedMs = elapsedMs, wallMs = TEN_PAST_TEN + elapsedMs)

    override fun lookAgainAt(elapsedMs: Long?) = Unit

    override fun show(scene: ClockScene) = Unit

    override fun sound(): Boolean = true

    override fun hush() {
        hushed++
    }

    companion object {
        private const val BOOT = 1
        private const val START_MS = 3_600_000L
        private const val TEN_PAST_TEN = 1_767_002_400_000L - START_MS

        fun running(leftMinutes: Double, ofMinutes: Int = 20, id: String = "meal"): ClockTimer = ClockTimer(
            id,
            ReadyTimer.MEAL.face,
            ofMinutes * TimerLengths.MINUTE_MS,
            TimerState.Running(
                Reading(BOOT, START_MS, TEN_PAST_TEN + START_MS),
                (leftMinutes * TimerLengths.MINUTE_MS).toLong(),
                ofMinutes * TimerLengths.MINUTE_MS,
            ),
            tally = Tally(),
        )
    }
}
