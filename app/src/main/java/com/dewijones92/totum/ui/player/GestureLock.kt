package com.dewijones92.totum.ui.player

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class GestureLockFlag(val key: String) {
    LOCKED("locked"),

    /** Whether the one-off tip that points at the padlock button has been shown on this device. */
    TIP_SHOWN("tip-shown"),
    SWIPES_OFF("swipes-off"),
}

/**
 * Where the gesture lock's flags are kept between launches. The store is the whole
 * persistence story, so a test can stand in for the phone's preferences.
 */
interface GestureLockStore {
    fun load(flag: GestureLockFlag): Boolean
    fun save(flag: GestureLockFlag, on: Boolean)
}

class InMemoryGestureLockStore : GestureLockStore {
    private val held = mutableSetOf<GestureLockFlag>()

    override fun load(flag: GestureLockFlag): Boolean = flag in held

    override fun save(flag: GestureLockFlag, on: Boolean) {
        if (on) held += flag else held -= flag
    }
}

class SharedPrefsGestureLockStore(private val prefs: SharedPreferences) : GestureLockStore {
    override fun load(flag: GestureLockFlag): Boolean = prefs.getBoolean(flag.key, false)

    override fun save(flag: GestureLockFlag, on: Boolean) {
        prefs.edit { putBoolean(flag.key, on) }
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
 *
 * Beside the padlock it keeps [swipesOff] (ADR 261), which stops only the brightness and
 * volume swipes. The two are independent, and neither changes the other.
 */
class GestureLock(private val store: GestureLockStore) {
    private val lockedState = MutableStateFlow(store.load(GestureLockFlag.LOCKED))
    val locked: StateFlow<Boolean> = lockedState.asStateFlow()

    private val swipesOffState = MutableStateFlow(store.load(GestureLockFlag.SWIPES_OFF))
    val swipesOff: StateFlow<Boolean> = swipesOffState.asStateFlow()

    fun set(locked: Boolean, why: String) {
        if (!lockedState.keep(GestureLockFlag.LOCKED, locked)) {
            Diag.log(TAG, "already ${if (locked) "locked" else "unlocked"}; asked again from $why")
            return
        }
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

    fun setSwipesOff(off: Boolean, why: String) {
        val now = if (off) "off" else "on"
        if (!swipesOffState.keep(GestureLockFlag.SWIPES_OFF, off)) {
            Diag.log(TAG, "dewidebug brightness and volume swipes already $now; asked again from $why")
            return
        }
        Diag.log(TAG, "dewidebug brightness and volume swipes switched $now from $why; kept until switched back")
        FirstUses.note(FirstUses.Feature.SWIPES_SWITCHED, "asked from $why", "swipes $now")
    }

    fun toggleSwipes(why: String) = setSwipesOff(!swipesOffState.value, why)

    fun diagnostics(): Map<String, String> = mapOf(
        "player.padlock" to if (lockedState.value) "locked" else "unlocked",
        "player.brightnessAndVolumeSwipes" to if (swipesOffState.value) "off" else "on",
    )

    private fun MutableStateFlow<Boolean>.keep(flag: GestureLockFlag, on: Boolean): Boolean {
        if (value == on) return false
        store.save(flag, on)
        value = on
        return true
    }

    /** True the first time only: the caller shows the tip that points at the padlock button. */
    fun takeTip(): Boolean {
        if (store.load(GestureLockFlag.TIP_SHOWN)) return false
        store.save(GestureLockFlag.TIP_SHOWN, true)
        Diag.log(TAG, "first unlocked fullscreen video on this device: showing the tip about the padlock button")
        return true
    }

    private companion object {
        const val TAG = "gesturelock"
    }
}

/**
 * The padlock and the swipes switch as the fullscreen stage sees them. A player with no lock of its
 * own (the windowed one, another device's) passes null and gets neither button, no hold and no tip.
 */
class GestureLockControls(
    val locked: Boolean,
    val toggle: (why: String) -> Unit,
    val takeTip: () -> Boolean,
    val swipesOff: Boolean,
    val toggleSwipes: (why: String) -> Unit,
)

@Composable
internal fun rememberGestureLockControls(lock: GestureLock): GestureLockControls {
    val locked by lock.locked.collectAsStateWithLifecycle()
    val swipesOff by lock.swipesOff.collectAsStateWithLifecycle()
    return remember(lock, locked, swipesOff) {
        GestureLockControls(locked, lock::toggle, lock::takeTip, swipesOff, lock::toggleSwipes)
    }
}
