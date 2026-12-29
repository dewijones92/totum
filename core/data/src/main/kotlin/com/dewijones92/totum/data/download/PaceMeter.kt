package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadPace

/** The speed over the last ten seconds, so that one slow second does not make the time left jump. */
internal class PaceMeter {

    private class Seen(val atMs: Long, val bytes: Long)

    private val seen = ArrayDeque<Seen>()

    fun saw(atMs: Long, bytes: Long, totalBytes: Long?): DownloadPace? {
        // Fewer bytes than before is another file: the sound of a film after its picture, or a fresh start.
        if (seen.lastOrNull()?.let { bytes < it.bytes } == true) seen.clear()
        seen.addLast(Seen(atMs, bytes))
        while (seen.size > 2 && atMs - seen.first().atMs > WINDOW_MS) seen.removeFirst()
        val spanMs = atMs - seen.first().atMs
        if (spanMs < ENOUGH_MS) return null
        val speed = (bytes - seen.first().bytes) * MS_PER_S / spanMs
        if (speed <= 0) return null
        val left = totalBytes?.takeIf { spanMs >= STEADY_MS }?.let { (it - bytes).coerceAtLeast(0) / speed }
        return DownloadPace(speed, left)
    }

    private companion object {
        const val WINDOW_MS = 10_000L
        const val ENOUGH_MS = 2_000L
        const val STEADY_MS = 5_000L
        const val MS_PER_S = 1_000L
    }
}
