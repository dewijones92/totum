package com.dewijones92.totum.ui.kids

import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.diagnostics.quick.findActivity
import com.dewijones92.totum.kids.KidsCorner
import java.util.EnumMap

internal enum class Showing { FIRST_SCREEN, JOURNEY, GAME, VOYAGE, RIDE, EVENING }

internal class Pace {
    var falls by mutableStateOf(true)
        private set
    private var showing = Showing.FIRST_SCREEN
    private var falling = false
    private var stretch = 0
    private var lateInIt = 0
    private val drawn = EnumMap<Showing, Drawn>(Showing::class.java)

    private class Drawn(var all: Int = 0, var late: Int = 0, var longestMs: Long = 0)

    fun now(showing: Showing, falling: Boolean) {
        this.showing = showing
        this.falling = falling
    }

    fun took(ms: Long) {
        val late = ms > LATE_OVER_MS
        val here = drawn.getOrPut(showing) { Drawn() }
        here.all++
        if (late) here.late++
        here.longestMs = maxOf(here.longestMs, ms)
        if (here.all % TOLD_EVERY == 0) {
            Vitals.set("$VITAL${showing.name.lowercase()}", "${share(here)}% late, the longest ${here.longestMs}ms")
        }
        if (falling && falls) isItTooMuch(late)
    }

    private fun share(here: Drawn) = here.late * ALL / here.all

    private fun isItTooMuch(late: Boolean) {
        stretch++
        if (late) lateInIt++
        if (stretch < STRETCH) return
        if (lateInIt * ALL >= STRETCH * TOO_MANY) {
            falls = false
            Vitals.set("${VITAL}stopped_falling", "$lateInIt of $STRETCH pictures were late")
            Diag.log(KidsCorner.TAG, "$lateInIt of $STRETCH pictures took over ${LATE_OVER_MS}ms; it stops falling")
        }
        stretch = 0
        lateInIt = 0
    }

    companion object {
        const val VITAL = "kids.pictures."
        const val LATE_OVER_MS = 34L
        const val STRETCH = 90
        private const val TOO_MANY = 40
        private const val TOLD_EVERY = 30
        private const val ALL = 100
    }
}

@Composable
internal fun rememberPace(): Pace {
    val pace = remember { Pace() }
    val window = LocalContext.current.findActivity()?.window
    DisposableEffect(window) {
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            pace.took(metrics.getMetric(FrameMetrics.TOTAL_DURATION) / NANOS_IN_A_MS)
        }
        window?.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper()))
        onDispose { window?.removeOnFrameMetricsAvailableListener(listener) }
    }
    return pace
}

private const val NANOS_IN_A_MS = 1_000_000L
