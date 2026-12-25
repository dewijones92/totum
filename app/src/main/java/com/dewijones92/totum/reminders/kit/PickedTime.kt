package com.dewijones92.totum.reminders.kit

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.isInputValid
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.Diag
import java.time.LocalTime

/** The time on a clock dial or in the two typed fields: only a time that the screen shows can be taken. */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
class PickedTime internal constructor(internal val dial: TimePickerState, typing: MutableState<Boolean>) {
    var typing by typing
        private set

    /** Null while the typed numbers are not a time, such as 25 in the hours. */
    val shown: LocalTime?
        get() = if (dial.isInputValid) LocalTime.of(dial.hour, dial.minute) else null

    fun take(onPick: (LocalTime) -> Unit) {
        val time = shown ?: return
        Diag.log(TAG, "dewidebug time picker: $time taken, ${if (typing) "typed" else "from the dial"}")
        onPick(time)
    }

    internal fun switchBetweenDialAndTyping() {
        if (shown == null) {
            Diag.log(
                TAG,
                "dewidebug time picker: left ${dial.hourInput}:${dial.minuteInput}, which is not a time; " +
                    "the dial shows ${LocalTime.of(dial.hour, dial.minute)}",
            )
        }
        dial.hourInput = dial.hour
        dial.minuteInput = dial.minute
        typing = !typing
    }

    private companion object {
        const val TAG = "reminders"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberPickedTime(initial: LocalTime): PickedTime {
    val dial = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    val typing = rememberSaveable { mutableStateOf(false) }
    return remember(dial, typing) { PickedTime(dial, typing) }
}
