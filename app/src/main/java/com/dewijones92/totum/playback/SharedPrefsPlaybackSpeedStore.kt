package com.dewijones92.totum.playback

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * [PlaybackSpeedStore] backed by [android.content.SharedPreferences] — one value for everything.
 *
 * The per-source entries the old version wrote are simply left behind rather than migrated. They
 * are a speed each, on a key that is now never read; the alternative is guessing which of them
 * should become the single global value, and guessing would change the speed on its own, which is
 * the whole thing being fixed.
 */
public class SharedPrefsPlaybackSpeedStore(context: Context) : PlaybackSpeedStore {

    private val prefs = context.getSharedPreferences("totum_playback_speed", Context.MODE_PRIVATE)

    private val chosenSpeed = MutableStateFlow(DEFAULT_PLAYBACK_SPEED)

    override val chosen: StateFlow<Float> = chosenSpeed.asStateFlow()

    private val savedCount = MutableStateFlow(0)

    /** Moves with each choice that is saved, so a backup follows. Reading moves nothing. */
    val saves: StateFlow<Int> = savedCount.asStateFlow()

    /** Null when no speed was ever chosen on this phone, which [speed] does not tell from the ordinary one. */
    fun speedChosen(): Float? = if (KEY_SPEED in prefs) prefs.getFloat(KEY_SPEED, DEFAULT_PLAYBACK_SPEED) else null

    fun skipSilenceChosen(): Boolean? =
        if (KEY_SKIP_SILENCE in prefs) prefs.getBoolean(KEY_SKIP_SILENCE, false) else null

    /** From a backup, for what was never chosen here. What plays goes on as it is. */
    fun addRestored(speed: Float?, skipSilence: Boolean?) {
        prefs.edit {
            speed?.let { putFloat(KEY_SPEED, it) }
            skipSilence?.let { putBoolean(KEY_SKIP_SILENCE, it) }
        }
        speed?.let { chosenSpeed.value = it }
    }

    override suspend fun speed(): Float = withContext(Dispatchers.IO) {
        prefs.getFloat(KEY_SPEED, DEFAULT_PLAYBACK_SPEED).also { chosenSpeed.value = it }
    }

    override suspend fun save(speed: Float): Unit = withContext(Dispatchers.IO) {
        prefs.edit { putFloat(KEY_SPEED, speed) }
        chosenSpeed.value = speed
        savedCount.update { it + 1 }
    }

    override suspend fun skipSilence(): Boolean = withContext(Dispatchers.IO) {
        prefs.getBoolean(KEY_SKIP_SILENCE, false)
    }

    override suspend fun saveSkipSilence(on: Boolean): Unit = withContext(Dispatchers.IO) {
        prefs.edit { putBoolean(KEY_SKIP_SILENCE, on) }
        savedCount.update { it + 1 }
    }

    private companion object {
        /** Deliberately not a SourceId, so it cannot collide with the old per-source entries. */
        const val KEY_SPEED = "speed"
        const val KEY_SKIP_SILENCE = "skipSilence"
    }
}
