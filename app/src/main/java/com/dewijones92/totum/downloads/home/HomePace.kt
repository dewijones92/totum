package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

internal class HomePace(
    private val pacing: Pacing,
    private val online: () -> Boolean,
    private val tag: String,
) {
    private val missed = AtomicInteger()

    @Volatile
    private var sleepingSlowly = false
    private var said = NORMAL

    fun missedOne() {
        missed.incrementAndGet()
    }

    fun answeredDuringASlowSleep(): Boolean {
        missed.set(0)
        return sleepingSlowly
    }

    suspend fun pause(busy: Boolean, waiting: Boolean, wake: ReceiveChannel<String>): String {
        val usual = when {
            busy -> pacing.pollMs
            waiting -> pacing.outboxMs
            else -> pacing.idleMs
        }
        val misses = missed.get()
        val (pace, sleepMs) = when {
            misses == 0 -> NORMAL to usual
            !online() -> "the phone is offline" to pacing.idleMs
            misses >= MISSES_BEFORE_SLOWING -> "home is not answering" to maxOf(usual, pacing.outboxMs)
            else -> said to usual
        }
        if (pace != said) {
            said = pace
            Diag.log(
                tag,
                "dewidebug asking home at a new pace: $pace, next in ${sleepMs}ms [missed=$misses busy=$busy]",
            )
        }
        sleepingSlowly = sleepMs > usual
        return try {
            withTimeoutOrNull(sleepMs) { wake.receive() } ?: "tick"
        } finally {
            sleepingSlowly = false
        }
    }

    private companion object {
        const val NORMAL = "home answers"
        const val MISSES_BEFORE_SLOWING = 3
    }
}
