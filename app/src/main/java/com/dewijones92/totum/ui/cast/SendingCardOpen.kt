package com.dewijones92.totum.ui.cast

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether the card "What is happening" is open. Whoever opens it once finds it open the next time. */
class SendingCardOpen(private val prefs: SharedPreferences? = null) {

    private val state = MutableStateFlow(prefs?.getBoolean(OPEN, false) ?: false)
    val open: StateFlow<Boolean> = state.asStateFlow()

    fun set(open: Boolean) {
        state.value = open
        prefs?.edit { putBoolean(OPEN, open) }
        Diag.log("cast", "dewidebug the card of what happens on the device was ${if (open) "opened" else "closed"}")
    }

    companion object {
        private const val OPEN = "open"

        fun keptOnThisPhone(context: Context): SendingCardOpen =
            SendingCardOpen(context.getSharedPreferences("totum_sending_card", Context.MODE_PRIVATE))
    }
}

val LocalSendingCardOpen = staticCompositionLocalOf { SendingCardOpen() }
