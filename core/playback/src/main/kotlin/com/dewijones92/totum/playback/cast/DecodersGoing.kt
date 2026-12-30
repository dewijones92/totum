package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import kotlin.concurrent.thread

/**
 * The one way out for the decoders of the library. Its `release()` waits for the thread that decodes, and then frees
 * the memory that thread works in. But an interrupt ends that wait, and an interrupt is how a production is stopped.
 * The memory was then freed too early, and the whole app ended. So a decoder goes on a thread that nobody interrupts.
 */
internal class DecodersGoing(private val most: Int = MOST, private val waitsMs: Long = WAITS_MS) {
    private val lock = Object()
    private var going = 0

    val stillGoing: Int get() = synchronized(lock) { going }

    /** Quick jumps leave no heap of old decoders behind: a new one is made once fewer than [most] are still going. */
    fun <T> whenFewAreGoing(make: () -> T): T {
        val until = System.nanoTime() + waitsMs * NANOS_IN_MS
        synchronized(lock) {
            while (going >= most) {
                val leftMs = (until - System.nanoTime()) / NANOS_IN_MS
                check(leftMs > 0) { "$going decoders are still being let go after ${waitsMs}ms" }
                lock.wait(leftMs)
            }
        }
        return make()
    }

    /** Comes back once the decoder is gone. An interrupt in the meantime is not lost: the caller has it afterwards. */
    fun letGo(name: String, release: () -> Unit) {
        val began = System.nanoTime()
        val now = synchronized(lock) { ++going }
        val goes = thread(name = "cast-decoder-goes") {
            runCatching(release).onFailure { Diag.warn("cast", "dewidebug $name could not be let go", it) }
            synchronized(lock) {
                going--
                lock.notifyAll()
            }
        }
        val wasInterrupted = waitedToTheEnd(goes)
        Diag.log(
            "cast",
            "dewidebug $name is let go after ${(System.nanoTime() - began) / NANOS_IN_MS}ms " +
                "[going at once=$now of $most stopped by an interrupt=$wasInterrupted]",
        )
        if (wasInterrupted) Thread.currentThread().interrupt()
    }

    private fun waitedToTheEnd(goes: Thread): Boolean {
        var wasInterrupted = false
        while (true) {
            try {
                goes.join()
                return wasInterrupted
            } catch (_: InterruptedException) {
                wasInterrupted = true
            }
        }
    }

    companion object {
        /** All of the app's, whatever they decode. */
        val ofTheApp = DecodersGoing()

        private const val MOST = 4
        private const val WAITS_MS = 5_000L
        private const val NANOS_IN_MS = 1_000_000L
    }
}
