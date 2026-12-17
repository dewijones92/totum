package com.dewijones92.totum.data.targets

public enum class SwitchOffSource(public val words: String) {
    PI_TIMER("the timer armed on the Pi"),
    SAVED_PREFERENCE("the choice saved on this phone"),
    PENDING_TICK("a tick on this phone the Pi has not confirmed yet"),
}

public data class PendingSwitchOff(val targetId: String, val switchOff: Boolean, val tickedAtMs: Long)

public data class PendingEnd(val why: String, val timedOut: Boolean)

public data class SwitchOffBox(
    val checked: Boolean,
    val source: SwitchOffSource,
    val pendingEnded: PendingEnd? = null,
)

public const val SWITCH_OFF_CONFIRM_MS: Long = 6_000L

public fun switchOffBox(sleep: TargetSleep?, saved: Boolean): SwitchOffBox =
    if (sleep != null && sleep.kind != SleepKind.OFF) {
        SwitchOffBox(sleep.switchesOff, SwitchOffSource.PI_TIMER)
    } else {
        SwitchOffBox(saved, SwitchOffSource.SAVED_PREFERENCE)
    }

public fun switchOffBox(
    state: TargetState,
    saved: Boolean,
    pending: PendingSwitchOff?,
    nowMs: Long,
): SwitchOffBox {
    val reported = switchOffBox(state.sleep, saved)
    if (pending == null) return reported
    val ended = pendingEnd(state.target.id, reported, pending, nowMs - pending.tickedAtMs)
        ?: return SwitchOffBox(pending.switchOff, SwitchOffSource.PENDING_TICK)
    return reported.copy(pendingEnded = ended)
}

private fun pendingEnd(id: String, reported: SwitchOffBox, pending: PendingSwitchOff, waitedMs: Long): PendingEnd? =
    when {
        pending.targetId != id -> PendingEnd("the tick was on ${pending.targetId}, not on $id", timedOut = false)
        reported.source != SwitchOffSource.PI_TIMER -> PendingEnd(
            "no timer is armed on the Pi any more [waited=${waitedMs}ms], so the box shows the choice saved on " +
                "this phone",
            timedOut = false,
        )
        reported.checked == pending.switchOff -> PendingEnd(
            "the Pi confirmed switchOff=${pending.switchOff} after ${waitedMs}ms",
            timedOut = false,
        )
        waitedMs >= SWITCH_OFF_CONFIRM_MS -> PendingEnd(
            "the Pi did not confirm the switch off within ${SWITCH_OFF_CONFIRM_MS / MS_PER_SECOND} s; " +
                "showing what it reports [ticked=${pending.switchOff} piSwitchesOff=${reported.checked} " +
                "waited=${waitedMs}ms]",
            timedOut = true,
        )
        else -> null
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
