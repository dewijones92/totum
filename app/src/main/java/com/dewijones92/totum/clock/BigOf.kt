package com.dewijones92.totum.clock

sealed interface BigOf {
    val key: String

    data class Timer(val id: String) : BigOf {
        override val key: String get() = "$TIMER$id"
    }

    data class Ready(val readyId: String) : BigOf {
        override val key: String get() = "$READY$readyId"
    }

    data object Stopwatch : BigOf {
        override val key: String get() = "stopwatch"
    }

    data object Clock : BigOf {
        override val key: String get() = "clock"
    }

    companion object {
        private const val TIMER = "timer:"
        private const val READY = "ready:"

        fun fromKey(key: String?): BigOf? = when {
            key == null -> null
            key == Stopwatch.key -> Stopwatch
            key == Clock.key -> Clock
            key.startsWith(TIMER) -> Timer(key.removePrefix(TIMER))
            key.startsWith(READY) -> Ready(key.removePrefix(READY))
            else -> null
        }
    }
}

internal fun ClockMemory.shownFor(asked: BigOf): BigOf? = when (asked) {
    is BigOf.Timer -> asked.takeIf { timer(asked.id) != null }
    is BigOf.Ready ->
        going(asked.readyId)?.let { BigOf.Timer(it.id) } ?: asked.takeIf { readyTimer(asked.readyId) != null }
    BigOf.Stopwatch, BigOf.Clock -> asked
}

internal fun ClockMemory.staysWhileLocked(big: BigOf?, now: Reading): BigOf =
    big?.let(::shownFor) ?: whatTheLockGuards(now)

internal fun ClockMemory.whatTheLockGuards(now: Reading): BigOf =
    (soonest(now) ?: timers.lastOrNull())?.let { BigOf.Timer(it.id) } ?: BigOf.Clock
