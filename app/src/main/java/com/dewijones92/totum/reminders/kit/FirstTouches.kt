package com.dewijones92.totum.reminders.kit

import android.os.SystemClock
import android.view.MotionEvent

class FirstTouches(private val now: () -> Long = SystemClock::uptimeMillis) {
    private var shownAt: Long? = null
    private var dropping = false

    fun shown() {
        if (shownAt == null) shownAt = now()
    }

    fun drops(action: Int): Boolean {
        if (action == MotionEvent.ACTION_DOWN) dropping = shownAt?.let { now() - it < SETTLES_MS } ?: true
        return dropping
    }

    companion object {
        const val SETTLES_MS = 1_200L
    }
}
