package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/**
 * One answer about another service, asked for at most once every [keepMs] however many phones want it (ADR 271).
 *
 * A check that fails or hangs is an answer too: it counts as [ifItFails] and is kept as long as a good one, or a dead
 * service would be asked again by every request, and each would wait for it. While one request is asking, the others
 * get the answer before; only the first ever has nobody to copy.
 */
internal class KeptAnswer<T : Any>(
    private val name: String,
    private val ifItFails: T,
    private val clock: () -> Long,
    private val keepMs: Long = KEEP_MS,
    private val waitMs: Long = WAIT_MS,
    private val ask: suspend () -> T,
) {
    private class Kept<T>(val value: T, val atMs: Long)

    private val asking = Mutex()
    private val answered = AtomicInteger()
    private val asked = AtomicInteger()

    @Volatile
    private var kept: Kept<T>? = null

    suspend fun now(): T {
        val count = answered.incrementAndGet()
        if (count % LOG_EVERY == 0) Diag.log("health", "🩺 $name: $count answers from ${asked.get()} checks")
        fresh()?.let { return it }
        if (!asking.tryLock()) {
            kept?.let { return it.value }
            asking.lock()
        }
        try {
            return fresh() ?: check().also { kept = Kept(it, clock()) }
        } finally {
            asking.unlock()
        }
    }

    // A clock set back makes the age negative: ask again rather than keep the answer until the clock catches up.
    private fun fresh(): T? = kept?.takeIf { clock() - it.atMs in 0 until keepMs }?.value

    private suspend fun check(): T {
        asked.incrementAndGet()
        val answer = withTimeoutOrNull(waitMs) {
            runCatching { ask() }.getOrElse { failure ->
                if (failure is CancellationException) throw failure
                Diag.warn("health", "$name: the check itself failed, so it counts as $ifItFails", failure)
                ifItFails
            }
        }
        if (answer == null) Diag.warn("health", "$name: no answer within ${waitMs}ms, so it counts as $ifItFails")
        return answer ?: ifItFails
    }

    private companion object {
        const val KEEP_MS = 15_000L
        const val WAIT_MS = 12_000L
        const val LOG_EVERY = 1_000
    }
}
