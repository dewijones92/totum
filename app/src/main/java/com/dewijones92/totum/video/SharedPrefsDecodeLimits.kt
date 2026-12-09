package com.dewijones92.totum.video

import android.content.SharedPreferences
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.DecodeLimits

class SharedPrefsDecodeLimits(private val prefs: SharedPreferences) {

    fun load(): DecodeLimits {
        val limits = DecodeLimits.restore(prefs.getString(KEY, "").orEmpty())
        Diag.log(
            "playback",
            "dewidebug device decode limits restored [limits=${limits.explain(1f, System.currentTimeMillis())}]"
        )
        return limits
    }

    fun save(limits: DecodeLimits) {
        prefs.edit { putString(KEY, limits.export()) }
    }

    private companion object {
        const val KEY = "decode_limits"
    }
}
