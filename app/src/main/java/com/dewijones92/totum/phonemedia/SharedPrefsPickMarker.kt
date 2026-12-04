package com.dewijones92.totum.phonemedia

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.data.phone.google.PickMarker

class SharedPrefsPickMarker(context: Context) : PickMarker {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun begin(phase: String, atMs: Long) {
        prefs.edit(commit = true) {
            putString(PHASE, phase)
            putLong(STARTED_AT, atMs)
        }
    }

    override fun phase(phase: String) {
        if (prefs.contains(PHASE)) prefs.edit(commit = true) { putString(PHASE, phase) }
    }

    override fun end() {
        prefs.edit(commit = true) { clear() }
    }

    override fun takeLeftBehind(): PickMarker.LeftBehind? {
        val phase = prefs.getString(PHASE, null) ?: return null
        val startedAtMs = prefs.getLong(STARTED_AT, 0L)
        prefs.edit(commit = true) { clear() }
        return PickMarker.LeftBehind(phase, startedAtMs)
    }

    private companion object {
        const val PREFS = "totum_google_photos_pick"
        const val PHASE = "phase"
        const val STARTED_AT = "started_at_ms"
    }
}
