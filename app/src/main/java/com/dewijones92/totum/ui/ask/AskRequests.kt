package com.dewijones92.totum.ui.ask

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AskRequests {
    const val ACTION_ASK = "com.dewijones92.totum.ASK"

    private val pending = MutableStateFlow<String?>(null)
    val requested: StateFlow<String?> = pending.asStateFlow()

    fun handle(intent: Intent, via: String) {
        if (intent.action != ACTION_ASK) return
        intent.action = null
        Diag.log("nav", "✨ Ask asked for by the home-screen shortcut via $via")
        open("the home-screen shortcut")
    }

    fun open(from: String) {
        pending.value = from
    }

    fun consumed() {
        pending.value = null
    }
}

@Composable
internal fun AnswerAskRequests(consume: Boolean, open: (String) -> Unit) {
    val asked by AskRequests.requested.collectAsState()
    LaunchedEffect(asked) {
        val from = asked ?: return@LaunchedEffect
        open(from)
        if (consume) AskRequests.consumed()
    }
}
