package com.dewijones92.totum.doors

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object FilledTimers {
    private val pending = MutableStateFlow<Knock.FillTimer?>(null)
    val waiting: StateFlow<Knock.FillTimer?> = pending.asStateFlow()

    fun fill(asked: Knock.FillTimer) {
        pending.value = asked
    }

    fun taken() {
        pending.value = null
    }
}
