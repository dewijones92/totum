package com.dewijones92.totum.playback

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * [VolumeBoostStore] backed by [android.content.SharedPreferences] — one value for everything.
 *
 * Old per-source entries are left behind rather than migrated, for the same reason as the speed
 * store: choosing one of them to become the global value would change the level on its own, which
 * is the thing being fixed.
 */
public class SharedPrefsVolumeBoostStore(context: Context) : VolumeBoostStore {

    private val prefs = context.getSharedPreferences("totum_volume_boost", Context.MODE_PRIVATE)

    init {
        val settings = context.getSharedPreferences("totum_settings", Context.MODE_PRIVATE)
        settings.getString(KEY_RETIRED_SPEECH_GATE, null)?.let { way ->
            val was = boostChosen()
            val now = was?.afterSpeechAware(way)
            if (now != null && now != was) prefs.edit(commit = true) { putString(KEY_BOOST, now.name) }
            settings.edit { remove(KEY_RETIRED_SPEECH_GATE) }
            Diag.log("boost", "the speech-aware boosts are gone: \"$way\" was stored, the boost was $was and is $now")
        }
    }

    private val savedCount = MutableStateFlow(0)

    /** Moves with each choice that is saved, so a backup follows. */
    val saves: StateFlow<Int> = savedCount.asStateFlow()

    /** Null when no boost was ever chosen on this phone. */
    fun boostChosen(): VolumeBoost? = prefs.getString(KEY_BOOST, null)?.let(VolumeBoost::fromStoredName)

    /** From a backup, for a phone where none was ever chosen. What plays goes on as it is. */
    fun addRestored(boost: VolumeBoost) {
        prefs.edit { putString(KEY_BOOST, boost.name) }
    }

    override suspend fun boost(): VolumeBoost = withContext(Dispatchers.IO) {
        // Via fromStoredName, so a level saved before the switch to automatic (LOW … MAX) keeps the
        // boost ON rather than silently reverting to OFF on upgrade.
        VolumeBoost.fromStoredName(prefs.getString(KEY_BOOST, null))
    }

    override suspend fun save(boost: VolumeBoost): Unit = withContext(Dispatchers.IO) {
        prefs.edit { putString(KEY_BOOST, boost.name) }
        savedCount.update { it + 1 }
    }

    private companion object {
        /** Not a SourceId, so it cannot collide with the old per-source entries. */
        const val KEY_BOOST = "boost"
        const val KEY_RETIRED_SPEECH_GATE = "speech_gate"
    }
}
