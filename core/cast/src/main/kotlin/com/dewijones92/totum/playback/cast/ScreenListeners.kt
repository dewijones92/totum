package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.util.concurrent.ConcurrentHashMap

public class ScreenWords(public val closed: String, public val silent: String)

public class ScreenListeners(
    private val link: ScreenLink,
    private val tag: String,
    private val words: ScreenWords,
    private val clock: () -> Long = System::currentTimeMillis,
    private val byeGraceMs: Long = BYE_GRACE_MS,
    private val goneAfterMs: Long = GONE_AFTER_MS,
) {
    private class Listener(
        val onReport: (ScreenReport) -> Unit,
        val onSeek: (Long) -> Unit,
        val onLost: (String) -> Unit,
    ) {
        @Volatile var lostTold = false
    }

    private val listeners = ConcurrentHashMap<String, Listener>()

    public fun listen(
        id: String,
        onReport: (ScreenReport) -> Unit,
        onSeek: (Long) -> Unit,
        onLost: (String) -> Unit,
    ) {
        listeners[id] = Listener(onReport, onSeek, onLost)
    }

    public fun forget(id: String) {
        listeners.remove(id)
    }

    public fun report(id: String, report: ScreenReport) {
        listeners[id]?.onReport?.invoke(report)
    }

    public fun seek(id: String, positionMs: Long) {
        val listener = listeners[id]
        if (listener == null) {
            Diag.warn(tag, "the seek bar on $id asked for ${positionMs}ms, but nothing is playing there; ignored")
        } else {
            listener.onSeek(positionMs)
        }
    }

    public fun sweep(): Unit = listeners.forEach { (id, listener) -> sweepOne(id, listener) }

    private fun sweepOne(id: String, listener: Listener) {
        val byeAt = link.screen(id)?.byeAtMs ?: 0L
        val pendingBye = byeAt != 0L && clock() - byeAt < byeGraceMs
        val reason = when {
            pendingBye -> return
            byeAt != 0L -> words.closed
            !link.heardWithin(id, goneAfterMs) -> words.silent
            else -> null
        }
        if (reason == null) {
            listener.lostTold = false
        } else if (!listener.lostTold) {
            listener.lostTold = true
            Diag.warn(tag, "$id: $reason (silent for at most ${goneAfterMs / MS_PER_S}s); telling its player")
            listener.onLost(reason)
        }
    }

    public companion object {
        public const val SWEEP_MS: Long = 1_000L
        private const val GONE_AFTER_MS = 30_000L
        private const val BYE_GRACE_MS = 1_500L
        private const val MS_PER_S = 1_000L
    }
}
