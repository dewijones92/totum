package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.util.concurrent.ConcurrentHashMap

internal class TooSlow(message: String) : IllegalStateException(message)

/** Whether this phone converts as fast as the film is watched. What was too much is remembered while it casts. */
internal class ConvertPace(
    private val tooHot: () -> Boolean = { false },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val tooMuch = ConcurrentHashMap<String, Int>()

    fun keepsUpWith(source: PictureProbe, shape: ConvertedShape): Boolean =
        shape.rung < (tooMuch["$source"] ?: Int.MAX_VALUE)

    fun wasTooMuch(source: PictureProbe, shape: ConvertedShape) {
        tooMuch.merge("$source", shape.rung, ::minOf)
    }

    fun forget() = tooMuch.clear()

    /** The first stretch, before the device gets the address. With nothing below it ([isLast]) real time is enough. */
    inner class Trial(private val isLast: Boolean) {
        private var began: Long? = null
        private var firstUs = 0L

        fun made(atUs: Long) {
            val from = began ?: now().also {
                began = it
                firstUs = atUs
            }
            val tookMs = now() - from
            val madeMs = (atUs - firstUs) / MICROS_PER_MILLI
            val enough = if (isLast) REAL_TIME else WITH_ROOM
            if (tookMs >= TRIAL_MS && madeMs * PERCENT < tookMs * enough) {
                throw TooSlow("${madeMs}ms of the film took ${tookMs}ms")
            }
        }
    }

    /** While it plays. It says once that it does not keep up. */
    inner class Watch(private val label: String, private val fallsBehind: (why: String) -> Unit) {
        private var slowInARow = 0
        private var pieces = 0
        private var told = false

        @Synchronized
        fun made(pieceMs: Long, tookMs: Long) {
            pieces++
            val percent = pieceMs * PERCENT / tookMs.coerceAtLeast(1)
            slowInARow = if (percent < REAL_TIME) slowInARow + 1 else 0
            if (pieces <= LOG_FIRST || pieces % LOG_EVERY == 0 || slowInARow > 0) {
                Diag.log(
                    "cast",
                    "dewidebug $label: a piece was made in ${tookMs}ms, $percent% of real time [too hot=${tooHot()}]",
                )
            }
            val why = when {
                told -> null
                slowInARow >= SLOW_PIECES -> "$slowInARow pieces in a row were made slower than they are watched"
                pieces > LOG_FIRST && tooHot() -> "the phone is too hot"
                else -> null
            } ?: return
            told = true
            fallsBehind(why)
        }
    }

    private companion object {
        const val MICROS_PER_MILLI = 1_000L
        const val PERCENT = 100
        const val REAL_TIME = 100
        const val WITH_ROOM = 120
        const val TRIAL_MS = 2_000L
        const val SLOW_PIECES = 3
        const val LOG_FIRST = 3
        const val LOG_EVERY = 15
    }
}
