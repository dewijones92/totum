package com.dewijones92.totum.stats

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.network.LinkQuality

class LinkWeakTracker(
    private val record: (StatEvent.LinkWeak) -> Unit,
    private val wallClockMs: () -> Long,
    private val monotonicMs: () -> Long,
) {
    private var weakSinceWall: Long? = null
    private var weakSinceMono = 0L

    fun observe(quality: LinkQuality) {
        val now = monotonicMs()
        val since = weakSinceWall
        when {
            quality == LinkQuality.WEAK && since == null -> {
                weakSinceWall = wallClockMs()
                weakSinceMono = now
                Diag.log("play-quality", "dewidebug link went weak: counting the time it stays weak")
            }
            quality == LinkQuality.WEAK && now - weakSinceMono >= CHUNK_MS -> {
                close(now, "still weak after ${CHUNK_MS / MS_PER_MINUTE} minutes, saved in a part")
                weakSinceWall = wallClockMs()
                weakSinceMono = now
            }
            quality != LinkQuality.WEAK && since != null -> {
                close(now, "link is $quality now")
                weakSinceWall = null
            }
        }
    }

    private fun close(now: Long, why: String) {
        val since = weakSinceWall ?: return
        val spent = now - weakSinceMono
        if (spent <= 0) return
        record(StatEvent.LinkWeak(since, spent))
        Diag.log("play-quality", "dewidebug weak span recorded ($why): spentMs=$spent")
    }

    private companion object {
        const val MS_PER_MINUTE = 60_000L
        const val CHUNK_MS = 10 * MS_PER_MINUTE
    }
}
