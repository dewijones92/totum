package com.dewijones92.totum.ui.kids

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Drive
import com.dewijones92.totum.kids.Ride
import kotlinx.coroutines.flow.first

internal class Driving(val ride: Ride, private val moves: Boolean) {
    var now by mutableStateOf(Drive(ride))
        private set
    var pushed by mutableStateOf(false)
        private set
    val met by derivedStateOf { now.met }
    val stands by derivedStateOf { now.stands }
    val waits by derivedStateOf { now.waits }
    val arrived by derivedStateOf { now.arrived }
    val leg by derivedStateOf { if (moves) 0 else now.met * 2 + if (now.at > 0f) 1 else 0 }

    val rests by derivedStateOf { now.at == 0f || now.stands }
    var farStandsAt: Float? by mutableStateOf(null)
        private set

    fun holdsTheFar(): Boolean {
        if (!rests || farStandsAt != null) return false
        farStandsAt = now.at
        return true
    }

    fun touched() {
        now = if (moves) now.touched() else now.leapt()
    }

    fun calledOn() {
        now = if (moves) now.calledOn() else now.leapt()
    }

    fun byTheChild(practice: Practice) {
        if (stands) practice.done(Act.TOOT) else if (!pushed) practice.done(Act.ROLL)
        pushed = true
    }

    suspend fun rolls(isHeld: () -> Boolean) {
        if (!moves) return
        var last = withFrameNanos { it }
        while (!now.arrived) {
            if (now.waits && !isHeld()) {
                snapshotFlow { now.waits && !isHeld() }.first { !it }
                last = withFrameNanos { it }
            }
            withFrameNanos { frame ->
                now = now.after(((frame - last) / NANOS).coerceAtMost(LONGEST_STEP), isHeld())
                last = frame
            }
        }
    }

    private companion object {
        const val NANOS = 1_000_000_000f
        const val LONGEST_STEP = 0.1f
    }
}
