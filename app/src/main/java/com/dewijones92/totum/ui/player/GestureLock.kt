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

    /** Whether the one-off tip that points at the padlock button has been shown on this device. */
    fun tipShown(): Boolean
    fun saveTipShown()
}

class InMemoryGestureLockStore(initial: Boolean = false) : GestureLockStore {
    private var held = initial
    private var tip = false

    override fun load(): Boolean = held

    override fun save(locked: Boolean) {
        held = locked
    }

    override fun tipShown(): Boolean = tip

    override fun saveTipShown() {
        tip = true
    }
}

class SharedPrefsGestureLockStore(private val prefs: SharedPreferences) : GestureLockStore {
    override fun load(): Boolean = prefs.getBoolean(KEY, false)

    override fun save(locked: Boolean) {
        prefs.edit { putBoolean(KEY, locked) }
    }

    override fun tipShown(): Boolean = prefs.getBoolean(TIP_KEY, false)

    override fun saveTipShown() {
        prefs.edit { putBoolean(TIP_KEY, true) }
    }

    private companion object {
        const val KEY = "locked"
        const val TIP_KEY = "tip-shown"
    }
}

fun sharedPrefsGestureLockStore(context: Context): GestureLockStore =
    SharedPrefsGestureLockStore(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))

private const val PREFS_NAME = "totum_gesture_lock"

/**
 * The fullscreen player's padlock (Dewi, 2026-12-23): while it is on, the screen takes
 * no touches at all — no tap for the controls, no seek, no brightness or volume
 * swipes — so handing the tablet to a child (or a bag, or an elbow) cannot change
 * anything. It is switched on by the padlock button in the fullscreen controls or by
 * holding the fullscreen picture for 3 seconds, and off
 * only by holding the top-left corner of the stage for 3 seconds, the corner being the
 * one place a child's hand does not rest for that long. This is NOT the kid lock
 * ([com.dewijones92.totum.kidlock.KidLock]), which pins the whole app to a bare video;
 * the padlock leaves the app and the video exactly where they were, behind a screen
 * that does not listen — though its unlock hold is the kid lock's, mirrored.
 *
 * The state is the user's until they switch it off: no timeout, no auto-off when a video
 * ends or fullscreen closes, and it is written to the store the moment it changes, so it
 * survives the app (or the tablet) restarting — a lock set before a reboot is still on
 * after it, which is the point of a lock you set for someone else. The flag only ever
 * applies to the fullscreen stage, so it cannot trap anyone outside the player: the
 * windowed player and the rest of the app never read it.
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
                "locked from $why: the screen takes no touches until the top-left corner is held for 3 s"
            } else {
                "unlocked from $why: the screen takes touches again"
            },
        )
    }

    fun toggle(why: String) = set(!lockedState.value, why)

    /** True the first time only: the caller shows the tip that points at the padlock button. */
    fun takeTip(): Boolean {
        if (store.tipShown()) return false
        store.saveTipShown()
        Diag.log(TAG, "first unlocked fullscreen video on this device: showing the tip about the padlock button")
        return true
    }

    private companion object {
        const val TAG = "gesturelock"
    }
}

/**
 * The padlock as the fullscreen stage sees it. A player with no lock of its own (the windowed one,
 * another device's) passes null and gets no button, no hold and no tip.
 */
class GestureLockControls(
    val locked: Boolean,
    val toggle: (why: String) -> Unit,
    val takeTip: () -> Boolean,
)
