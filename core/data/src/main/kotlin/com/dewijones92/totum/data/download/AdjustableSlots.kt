package com.dewijones92.totum.data.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

internal class AdjustableSlots(initialLimit: Int) {

    private val lock = Any()
    private val waiting = ArrayDeque<CompletableDeferred<Unit>>()

    var limit: Int = initialLimit.coerceAtLeast(1)
        private set

    var running: Int = 0
        private set

    val isFull: Boolean get() = synchronized(lock) { running >= limit }

    fun limitTo(next: Int) {
        synchronized(lock) {
            limit = next.coerceAtLeast(1)
            promote()
        }
    }

    suspend fun <T> withSlot(block: suspend () -> T): T {
        acquire()
        try {
            return block()
        } finally {
            release()
        }
    }

    private suspend fun acquire() {
        val waiter = synchronized(lock) {
            if (waiting.isEmpty() && running < limit) {
                running++
                null
            } else {
                CompletableDeferred<Unit>().also { waiting.addLast(it) }
            }
        } ?: return
        try {
            waiter.await()
        } catch (cancelled: CancellationException) {
            synchronized(lock) {
                if (!waiting.remove(waiter)) {
                    running--
                    promote()
                }
            }
            throw cancelled
        }
    }

    private fun release() {
        synchronized(lock) {
            running--
            promote()
        }
    }

    private fun promote() {
        while (running < limit && waiting.isNotEmpty()) {
            running++
            waiting.removeFirst().complete(Unit)
        }
    }
}
