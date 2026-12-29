package com.dewijones92.totum.ui.player

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.indexAt
import com.dewijones92.totum.karaoke.SungLine
import kotlin.math.abs

/**
 * Where the song is between two of the player's reports, which come twice a second. A report that agrees with this
 * clock to within [AGREES_MS] does not move it, or the colour would tremble with every report.
 */
internal class SongClock(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private var fromMs = 0L
    private var since = 0L
    private var pace = 0f

    val positionMs: Long get() = fromMs + ((now() - since) * pace).toLong()

    fun told(positionMs: Long, playing: Boolean, speed: Float) {
        val wanted = if (playing) speed else 0f
        val agrees = playing && wanted == pace && abs(positionMs - this.positionMs) <= AGREES_MS
        if (agrees) return
        fromMs = positionMs
        since = now()
        pace = wanted
    }

    private companion object {
        const val AGREES_MS = 80L
    }
}

/** What is drawn: the line that is sung, and how much of it. Set as often as wanted, it redraws only for a change. */
internal class SungPlace(private val lines: List<SungLine>) {
    var line by mutableIntStateOf(0)
        private set
    var sung by mutableFloatStateOf(0f)
        private set

    fun at(positionMs: Long) {
        line = lines.indexAt(positionMs).coerceAtLeast(0)
        sung = lines[line].sungAt(positionMs)
    }
}
