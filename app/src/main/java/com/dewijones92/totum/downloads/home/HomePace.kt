package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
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
        val offScreen = busy && !pacing.screenShown.value
        val usual = when {
            offScreen -> pacing.offScreenMs
            busy -> pacing.pollMs
            waiting -> pacing.outboxMs
            else -> pacing.idleMs
        }
        val misses = missed.get()
        val (pace, sleepMs) = when {
            misses == 0 -> (if (offScreen) OFF_SCREEN else NORMAL) to usual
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
            withTimeoutOrNull(sleepMs) { if (offScreen) wokenOrLookedAt(wake) else wake.receive() } ?: "tick"
        } finally {
            sleepingSlowly = false
        }
    }

    private suspend fun wokenOrLookedAt(wake: ReceiveChannel<String>): String = coroutineScope {
        val lookedAt = async { pacing.screenShown.first { it } }
        try {
            select {
                wake.onReceive { it }
                lookedAt.onAwait { "a screen is shown again" }
            }
        } finally {
            lookedAt.cancel()
        }
    }

    private companion object {
        const val NORMAL = "home answers"
        const val OFF_SCREEN = "home answers, and no screen is shown"
        const val MISSES_BEFORE_SLOWING = 3
    }
}
