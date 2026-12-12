package com.dewijones92.totum.video

import android.content.SharedPreferences
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.domain.DecodeLimits

class SharedPrefsDecodeLimits(private val prefs: SharedPreferences) {

    fun load(): DecodeLimits =
        restoreDecodeLimits(prefs.getString(KEY, "").orEmpty(), ::save, System.currentTimeMillis())

    fun save(limits: DecodeLimits) {
        prefs.edit { putString(KEY, limits.export()) }
    }

    private companion object {
        const val KEY = "decode_limits"
    }
}

internal fun restoreDecodeLimits(saved: String, save: (DecodeLimits) -> Unit, nowMs: Long): DecodeLimits {
    val limits = DecodeLimits.restore(saved)
    val legacy = DecodeLimits.legacyEntryCount(saved)
    if (legacy > 0) {
        save(limits)
        Diag.log(
            "playback",
            "dewidebug device decode limits: dropped $legacy limit(s) learned before the picture-on-screen " +
                "check, because a picture nobody could see was judged as a stall and taught them; " +
                "each is learned again only from a stall with a picture on screen"
        )
        FirstUses.note(
            FirstUses.Feature.DECODE_LIMITS_PURGED,
            "saved text had no picture-on-screen marker; dropped=$legacy",
            "emptied and saved with the marker; limits now ${limits.explain(1f, nowMs)}",
        )
    }
    Diag.log(
        "playback",
        "dewidebug device decode limits restored [limits=${limits.explain(1f, nowMs)}]"
    )
    return limits
}
