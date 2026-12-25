package com.dewijones92.totum.playback

/**
 * What a copy made from a stream says about how far it is: never less than before, though the cache may drop a part,
 * and never the whole length, because the file is still to be copied out and checked when the last byte is in.
 *
 * An unchanged number is told again. The download manager takes one report a second and drops the others, so a number
 * told once can be lost, and the next part may be minutes away.
 */
internal class CopyProgress(length: Long, private val tell: (heldBytes: Long, behindThePlayer: Boolean) -> Unit) {
    private val most = (length - maxOf(1L, length / HUNDREDTHS)).coerceAtLeast(0L)
    private var told = 0L

    fun held(bytes: Long, behindThePlayer: Boolean) {
        told = maxOf(told, bytes.coerceAtMost(most))
        tell(told, behindThePlayer)
    }

    private companion object {
        const val HUNDREDTHS = 100
    }
}
