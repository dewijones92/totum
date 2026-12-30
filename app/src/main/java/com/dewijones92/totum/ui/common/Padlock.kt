package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class Padlock(val tag: String, kept: Boolean, private val keep: (Boolean) -> Unit) {
    private val lockedState = MutableStateFlow(kept)
    val locked: StateFlow<Boolean> = lockedState.asStateFlow()

    fun set(locked: Boolean, why: String) {
        if (lockedState.value == locked) {
            Diag.log(tag, "already ${if (locked) "locked" else "unlocked"}; asked again from $why")
            return
        }
        keep(locked)
        lockedState.value = locked
        Diag.log(
            tag,
            if (locked) {
                "locked from $why: the screen takes no touches until the unlock icon is held for 3 s"
            } else {
                "unlocked from $why: the screen takes touches again"
            },
        )
    }

    fun toggle(why: String) = set(!lockedState.value, why)
}

class PadlockControls(val locked: Boolean, val tag: String, val toggle: (why: String) -> Unit)

@Composable
internal fun rememberPadlockControls(padlock: Padlock): PadlockControls {
    val locked by padlock.locked.collectAsStateWithLifecycle()
    return remember(padlock, locked) { PadlockControls(locked, padlock.tag, padlock::toggle) }
}
