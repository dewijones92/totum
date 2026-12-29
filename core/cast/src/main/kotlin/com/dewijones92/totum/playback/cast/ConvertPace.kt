package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.util.concurrent.ConcurrentHashMap

internal class TooSlow(message: String, val wasAlone: Boolean) : IllegalStateException(message)

/** Whether this phone converts as fast as the film is watched. What was too much is remembered while it casts. */
internal class ConvertPace(
    private val tooHot: () -> Boolean = { false },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val tooMuch = ConcurrentHashMap<String, Int>()
    private val running = mutableListOf<Turn>()
    private val trials = Any()

    fun keepsUpWith(source: PictureProbe, shape: ConvertedShape): Boolean =
        shape.rung < (tooMuch["$source"] ?: Int.MAX_VALUE)

    fun wasTooMuch(source: PictureProbe, shape: ConvertedShape) {
        tooMuch.merge("$source", shape.rung, ::minOf)
    }

    fun forget() = tooMuch.clear()

    /**
     * What a stretch of work took. The codecs go on while the film is read, so with the time for reading simply taken
     * off a slow phone would look fast. But where it is nearly all of the time, the codecs waited for the source.
     */
    class Took(val ms: Long, private val readNs: Long) {
        val readMs: Long get() = readNs / NANOS_PER_MILLI
        val isTheSource: Boolean get() = readMs * PERCENT >= ms * NEARLY_ALL
    }

    /** Films are opened together, as with a queue, and side by side each would find the phone too slow. */
    fun <T> oneByOne(trial: () -> T): T = synchronized(trials, trial)

    /**
     * What one film converts. Next to another film's converter it is slower, and it may find the phone's own codecs
     * taken, so what is timed then says nothing of this phone.
     */
    inner class Turn {
        private var hadCompany = false

        fun begins() = synchronized(running) {
            running += this
            running.forEach { it.looksAround() }
        }

        fun ends() {
            synchronized(running) { running -= this }
        }

        /** Since this was last asked. */
        fun wasAlone(): Boolean = synchronized(running) {
            val was = !hadCompany
            hadCompany = false
            looksAround()
            was
        }

        private fun looksAround() {
            if (running.any { it !== this }) hadCompany = true
        }
    }

    /** The first stretch, before the device gets the address. With nothing below it ([isLast]) real time is enough. */
    inner class Trial(private val isLast: Boolean, private val turn: Turn) {
        private var began: Long? = null
        private var firstUs = 0L
        private var readNs = 0L

        fun hasRead(ns: Long) {
            readNs += ns
        }

        fun made(atUs: Long) {
            val from = began ?: now().also {
                began = it
                firstUs = atUs
                readNs = 0
            }
            val tookMs = now() - from
            val madeMs = (atUs - firstUs) / MICROS_PER_MILLI
            val enough = if (isLast) REAL_TIME else WITH_ROOM
            if (tookMs >= TRIAL_MS && madeMs * PERCENT < tookMs * enough) {
                val wasAlone = turn.wasAlone()
                val took = Took(tookMs, readNs)
                if (!took.isTheSource && (!isLast || wasAlone)) {
                    throw TooSlow("${madeMs}ms of the film took ${tookMs}ms, ${took.readMs}ms of it to read", wasAlone)
                }
                Diag.log(
                    "cast",
                    "dewidebug a trial goes on: ${madeMs}ms of the film took ${tookMs}ms " +
                        "[to read=${took.readMs}ms, alone=$wasAlone]",
                )
                began = null
            }
        }
    }

    /** While it plays. It says once that it does not keep up. */
    inner class Watch(private val label: String, private val fallsBehind: (why: String) -> Unit) {
        private var slowInARow = 0
        private var pieces = 0
        private var told = false

        @Synchronized
        fun made(pieceMs: Long, took: Took, wasAlone: Boolean) {
            pieces++
            val percent = pieceMs * PERCENT / took.ms.coerceAtLeast(1)
            slowInARow = when {
                percent >= REAL_TIME -> 0
                wasAlone && !took.isTheSource -> slowInARow + 1
                else -> slowInARow
            }
            if (pieces <= LOG_FIRST || pieces % LOG_EVERY == 0 || percent < REAL_TIME) {
                Diag.log(
                    "cast",
                    "dewidebug $label: a piece was made in ${took.ms}ms, $percent% of real time " +
                        "[to read=${took.readMs}ms, too hot=${tooHot()}, alone=$wasAlone]",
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
        const val NANOS_PER_MILLI = 1_000_000L
        const val NEARLY_ALL = 75
        const val PERCENT = 100
        const val REAL_TIME = 100
        const val WITH_ROOM = 120
        const val TRIAL_MS = 2_000L
        const val SLOW_PIECES = 3
        const val LOG_FIRST = 3
        const val LOG_EVERY = 15
    }
}
