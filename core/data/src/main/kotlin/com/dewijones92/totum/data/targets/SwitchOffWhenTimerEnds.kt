package com.dewijones92.totum.data.targets

public enum class SwitchOffSource(public val words: String) {
    PI_TIMER("the timer armed on the Pi"),
    SAVED_PREFERENCE("the choice saved on this phone"),
}

public data class SwitchOffBox(val checked: Boolean, val source: SwitchOffSource)

public fun switchOffBox(sleep: TargetSleep?, saved: Boolean): SwitchOffBox =
    if (sleep != null && sleep.kind != SleepKind.OFF) {
        SwitchOffBox(sleep.switchesOff, SwitchOffSource.PI_TIMER)
    } else {
        SwitchOffBox(saved, SwitchOffSource.SAVED_PREFERENCE)
    }

public sealed interface SwitchOffTick {
    public val why: String

    public data object NoTimer : SwitchOffTick {
        override val why: String = "no timer is armed, so the choice waits for the next one"
    }

    public data class UpdateTimer(val ask: TargetSleepAsk, override val why: String) : SwitchOffTick

    public data class CannotNameItems(override val why: String) : SwitchOffTick
}

public fun switchOffTick(state: TargetState, switchOff: Boolean): SwitchOffTick {
    val sleep = state.sleep ?: return SwitchOffTick.NoTimer
    return when (sleep.kind) {
        SleepKind.OFF -> SwitchOffTick.NoTimer
        SleepKind.AFTER_TIME -> SwitchOffTick.UpdateTimer(
            TargetSleepAsk(
                kind = SleepKind.AFTER_TIME,
                seconds = secondsLeft(sleep.remainingMs),
                fadeSeconds = sleep.fadeSeconds,
                title = sleep.title,
                switchOff = switchOff,
                onlySwitchOff = true,
            ),
            "a countdown is armed with ${sleep.remainingMs}ms left; the Pi keeps it and changes only the switch off " +
                "(a Pi too old to know that re-arms the same countdown from the time left)",
        )
        SleepKind.AFTER_ITEMS -> afterItems(state, sleep, switchOff)
    }
}

private fun afterItems(state: TargetState, sleep: TargetSleep, switchOff: Boolean): SwitchOffTick {
    val ids = state.entries.drop(state.at.coerceAtLeast(0)).take(sleep.itemsLeft).map { it.item.itemId }
    if (state.at < 0 || sleep.itemsLeft < 1 || ids.size != sleep.itemsLeft) {
        return SwitchOffTick.CannotNameItems(
            "a timer after ${sleep.itemsLeft} item(s) is armed, but this phone cannot name them from its copy of the " +
                "queue [at=${state.at} entries=${state.entries.size}], so nothing was sent and the Pi's timer stands",
        )
    }
    return SwitchOffTick.UpdateTimer(
        TargetSleepAsk(
            kind = SleepKind.AFTER_ITEMS,
            fadeSeconds = sleep.fadeSeconds,
            itemIds = ids,
            title = sleep.title,
            switchOff = switchOff,
            onlySwitchOff = true,
        ),
        "a timer after ${sleep.itemsLeft} item(s) is armed; the Pi keeps it and changes only the switch off " +
            "(a Pi too old to know that re-arms it on the ${ids.size} item(s) from the one playing, " +
            "ending ${ids.last()})",
    )
}

private fun secondsLeft(remainingMs: Long?): Int =
    ((remainingMs ?: 0L) + MS_PER_SECOND - 1).div(MS_PER_SECOND).toInt().coerceAtLeast(1)

private const val MS_PER_SECOND = 1_000L
