package com.dewijones92.totum.playback

public class PlayerLoudness(private val changed: () -> Unit) {
    private val lowerings = mutableSetOf<AutoCloseable>()
    private var fade = FULL

    public val level: Float
        @Synchronized get() = if (lowerings.isEmpty()) fade else fade * LOWERED

    public fun fadeTo(level: Float) {
        synchronized(this) { fade = level.coerceIn(0f, FULL) }
        changed()
    }

    public fun lower(): AutoCloseable {
        val lowering = Lowering()
        synchronized(this) { lowerings += lowering }
        changed()
        return lowering
    }

    private inner class Lowering : AutoCloseable {
        override fun close() {
            val wasLowered = synchronized(this@PlayerLoudness) { lowerings.remove(this) }
            if (wasLowered) changed()
        }
    }

    public companion object {
        public const val FULL: Float = 1f
        public const val LOWERED: Float = 0.25f
    }
}
