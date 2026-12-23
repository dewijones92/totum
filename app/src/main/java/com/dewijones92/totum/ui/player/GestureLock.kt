package com.dewijones92.totum.ui.player

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Where the gesture lock's state is kept between launches. One boolean; the store is the
 * whole persistence story, so a test can stand in for the phone's preferences.
 */
interface GestureLockStore {
    fun load(): Boolean
    fun save(locked: Boolean)
}

class InMemoryGestureLockStore(initial: Boolean = false) : GestureLockStore {
    private var held = initial

    override fun load(): Boolean = held

    override fun save(locked: Boolean) {
        held = locked
    }
}

class SharedPrefsGestureLockStore(private val prefs: SharedPreferences) : GestureLockStore {
    override fun load(): Boolean = prefs.getBoolean(KEY, false)

    override fun save(locked: Boolean) {
        prefs.edit { putBoolean(KEY, locked) }
    }

    private companion object {
        const val KEY = "locked"
    }
}

fun sharedPrefsGestureLockStore(context: Context): GestureLockStore =
    SharedPrefsGestureLockStore(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))

private const val PREFS_NAME = "totum_gesture_lock"

/**
 * The fullscreen player's gesture lock (Dewi, 2026-12-23): while it is on, the swipe
 * gestures that change brightness and volume do nothing, so handing the tablet to a child
 * (or a bag, or an elbow) cannot blast the volume or dim the picture. Everything else —
 * tap for controls, seek, play/pause — keeps working; this is NOT the kid lock
 * ([com.dewijones92.totum.kidlock.KidLock]), which pins the whole app to a bare video.
 *
 * The state is the user's until they switch it off: no timeout, no auto-off when a video
 * ends or fullscreen closes, and it is written to the store the moment it changes, so it
 * survives the app (or the tablet) restarting — a lock set before a reboot is still on
 * after it, which is the point of a lock you set for someone else.
 */
class GestureLock(private val store: GestureLockStore) {
    private val lockedState = MutableStateFlow(store.load())
    val locked: StateFlow<Boolean> = lockedState.asStateFlow()

    fun set(locked: Boolean, why: String) {
        if (lockedState.value == locked) {
            Diag.log(TAG, "already ${if (locked) "locked" else "unlocked"}; asked again from $why")
            return
        }
        store.save(locked)
        lockedState.value = locked
        Diag.log(
            TAG,
            if (locked) {
                "locked from $why: brightness and volume swipes are off until it is switched off"
            } else {
                "unlocked from $why: brightness and volume swipes work again"
            },
        )
    }

    fun toggle(why: String) = set(!lockedState.value, why)

    private companion object {
        const val TAG = "gesturelock"
    }
}
