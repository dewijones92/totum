package com.dewijones92.totum.playback

/**
 * What a copy made from a stream says about how far it is: never less than before, though the cache may drop a part,
 * and never the whole length, because the file is still to be copied out and checked when the last byte is in.
 */
internal class CopyProgress(length: Long, private val tell: (heldBytes: Long) -> Unit) {
    private val most = (length - maxOf(1L, length / HUNDREDTHS)).coerceAtLeast(0L)
    private var told = NOTHING_YET

    fun held(bytes: Long) {
        val now = bytes.coerceIn(0L, most)
        if (now <= told) return
        told = now
        tell(now)
    }

    private companion object {
        const val HUNDREDTHS = 100
        const val NOTHING_YET = -1L
    }
}
