package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.KEPT_PLACE_HOLDS_MS

internal class LoadingPlace(
    private val label: String,
    private val gaveUp: (askedMs: Long, receiverMs: Long) -> Unit = { _, _ -> },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Asked(val fromMs: Long, val sinceMs: Long) {
        @Volatile var used = 0
    }

    @Volatile
    private var asked: Asked? = null

    val isLoading: Boolean get() = asked != null

    fun begin(fromMs: Long, receiverMs: Long?, because: String) {
        asked = Asked(fromMs, clock())
        Diag.log(
            "targets",
            "dewidebug $label: loading from ${fromMs}ms ($because) [receiver says ${receiverMs ?: "unreadable"}ms " +
                "right now]; until it reports ${fromMs - REACHED_SLACK_MS}ms or later, the place is ${fromMs}ms",
        )
    }

    fun clear(why: String) {
        val was = asked ?: return
        asked = null
        Diag.log(
            "targets",
            "dewidebug $label: no longer loading from ${was.fromMs}ms ($why) [asked-for place used ${was.used} " +
                "time(s) while it loaded]",
        )
    }

    fun place(receiverMs: Long?, playing: Boolean): Long? {
        val waiting = asked ?: return receiverMs
        val waitedMs = clock() - waiting.sinceMs
        val reached = receiverMs != null &&
            receiverMs >= waiting.fromMs - REACHED_SLACK_MS &&
            (receiverMs > 0 || waiting.fromMs == 0L)
        if (reached) {
            clear(
                "the receiver reports ${receiverMs}ms, at or after the asked-for ${waiting.fromMs}ms, " +
                    "after ${waitedMs}ms",
            )
            return receiverMs
        }
        if (playing && waitedMs >= KEPT_PLACE_HOLDS_MS) {
            Diag.warn(
                "targets",
                "dewidebug $label: the receiver still says ${receiverMs ?: "unreadable"}ms, ${waitedMs}ms after " +
                    "a load from ${waiting.fromMs}ms, while playing; believing it again",
            )
            clear("gave up waiting for it to reach ${waiting.fromMs}ms")
            if (receiverMs != null) gaveUp(waiting.fromMs, receiverMs)
            return receiverMs
        }
        waiting.used++
        if (waiting.used == 1) {
            Diag.log(
                "targets",
                "dewidebug $label: position while loading: using the asked-for ${waiting.fromMs}ms, the receiver " +
                    "says ${receiverMs ?: "unreadable"}ms (not started) [waited=${waitedMs}ms]",
            )
        }
        return waiting.fromMs
    }

    private companion object {
        const val REACHED_SLACK_MS = 5_000L
    }
}
