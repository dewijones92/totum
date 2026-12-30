package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import kotlin.concurrent.thread

/**
 * The one way out for the decoders of the library. Its `release()` waits for the thread that decodes, and then frees
 * the memory that thread works in. But an interrupt ends that wait, and an interrupt is how a production is stopped.
 * The memory was then freed too early, and the whole app ended. So a decoder goes on a thread that nobody interrupts.
 */
internal class DecodersGoing(private val most: Int = MOST, private val patienceMs: Long = PATIENCE_MS) {
    private val lock = Object()
    private var going = 0
    private var leftBehind = 0

    val stillGoing: Int get() = synchronized(lock) { going + leftBehind }

    /**
     * Quick jumps leave no heap of old decoders behind: a new one waits until fewer than [most] are still going. When
     * they do not go it is made all the same, and nobody waits again for one that was left behind. A refusal would be
     * taken for a sound or a film this phone cannot decode.
     * An interrupt ends the wait, and with it the production, as it does everywhere else in one.
     */
    fun <T> whenFewAreGoing(make: () -> T): T {
        val began = System.nanoTime()
        val left = synchronized(lock) {
            while (going >= most && msSince(began) < patienceMs) lock.wait(leftOf(began))
            going
        }
        if (left >= most) {
            Diag.warn("cast", "dewidebug $left decoders are still going after ${patienceMs}ms, and one more is made")
        }
        return make()
    }

    /**
     * Comes back once the decoder is gone, or after [patienceMs]: the next picture waits for this one. A decoder that
     * hangs is left behind. An interrupt in the meantime is not lost: the caller has it afterwards.
     */
    fun letGo(name: String, release: () -> Unit) {
        val began = System.nanoTime()
        var isGone = false
        var isLeftBehind = false
        val now = synchronized(lock) { ++going }
        val goes = thread(name = "cast-decoder-goes") {
            runCatching(release).onFailure { Diag.warn("cast", "dewidebug $name could not be let go", it) }
            synchronized(lock) {
                isGone = true
                if (isLeftBehind) leftBehind-- else going--
                lock.notifyAll()
            }
        }
        val wasInterrupted = waitedFor(goes, began)
        val left = synchronized(lock) {
            isLeftBehind = !isGone
            if (isLeftBehind) {
                going--
                leftBehind++
                lock.notifyAll()
            }
            leftBehind
        }
        val how = "[going at once=$now of $most left behind=$left stopped by an interrupt=$wasInterrupted]"
        if (isLeftBehind) {
            Diag.warn("cast", "dewidebug $name is still not gone after ${msSince(began)}ms and is left behind $how")
        } else {
            Diag.log("cast", "dewidebug $name is let go after ${msSince(began)}ms $how")
        }
        if (wasInterrupted) Thread.currentThread().interrupt()
    }

    private fun waitedFor(goes: Thread, began: Long): Boolean {
        var wasInterrupted = false
        while (goes.isAlive && msSince(began) < patienceMs) {
            try {
                goes.join(leftOf(began))
            } catch (_: InterruptedException) {
                wasInterrupted = true
            }
        }
        return wasInterrupted
    }

    /** Never 0, which would be for ever. */
    private fun leftOf(began: Long): Long = (patienceMs - msSince(began)).coerceAtLeast(1)

    private fun msSince(nanos: Long): Long = (System.nanoTime() - nanos) / NANOS_IN_MS

    companion object {
        /** All of the app's, whatever they decode. */
        val ofTheApp = DecodersGoing()

        private const val MOST = 4
        private const val PATIENCE_MS = 3_000L
        private const val NANOS_IN_MS = 1_000_000L
    }
}
