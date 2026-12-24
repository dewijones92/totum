package com.dewijones92.totum.diagnostics

import kotlin.math.ceil

/** How many bytes to put in the next part, so that one takes about [TARGET_MS] on this link. */
internal class PartSizer(private val weakLink: () -> Boolean = { false }) {
    @Volatile
    var size: Int = START
        private set

    fun beginUpload() {
        if (weakLink()) size = minOf(size, WEAK_START)
    }

    fun took(bytes: Int, ms: Long) {
        val saysLittle = bytes < MIN || (bytes < size / 2 && ms < TARGET_MS)
        if (saysLittle) return
        val fits = bytes * TARGET_MS / ms.coerceAtLeast(1)
        size = fits.coerceAtMost(bytes.toLong() * GROWTH).coerceIn(MIN.toLong(), MAX.toLong()).toInt()
    }

    fun failed(bytes: Int) {
        size = (minOf(size, bytes) / 2).coerceAtLeast(MIN)
    }

    companion object {
        const val START = 256 * 1024
        const val WEAK_START = 64 * 1024
        const val MIN = 8 * 1024
        const val MAX = 4 * 1024 * 1024
        const val TARGET_MS = 12_000L
        private const val GROWTH = 4
    }
}

/**
 * Keeps requests inside what the Pi's nginx allows one phone: 10 a minute over all three report paths together,
 * with a burst of 5 on the state path. A few may go at once; after that one goes every [everyMs].
 */
internal class PartPacer(
    private val now: () -> Long,
    private val quick: Int = QUICK,
    private val everyMs: Long = EVERY_MS,
) {
    private var allowed = quick.toDouble()
    private var countedAtMs: Long? = null

    @Synchronized
    fun waitMs(): Long {
        refill()
        return if (allowed >= 1) 0 else ceil((1 - allowed) * everyMs).toLong()
    }

    @Synchronized
    fun started() {
        refill()
        allowed = (allowed - 1).coerceAtLeast(-quick.toDouble())
    }

    private fun refill() {
        val at = now()
        val since = (at - (countedAtMs ?: at)).coerceAtLeast(0)
        countedAtMs = at
        allowed = (allowed + since.toDouble() / everyMs).coerceAtMost(quick.toDouble())
    }

    companion object {
        const val QUICK = 4
        const val EVERY_MS = 7_000L
    }
}
