package com.dewijones92.totum.phonemedia

import com.dewijones92.totum.data.phone.google.PickerState

enum class PickPhase { SIGNING_IN, CHOOSING, WORKING }

fun PickerState.phase(): PickPhase? = when (this) {
    PickerState.SigningIn -> PickPhase.SIGNING_IN
    is PickerState.WaitingForPick -> PickPhase.CHOOSING
    PickerState.CreatingSession, is PickerState.ReadingPicks, is PickerState.Importing -> PickPhase.WORKING
    else -> null
}

interface PickKeepAlive {
    fun begin(onCancel: () -> Unit)

    fun update(phase: PickPhase)

    fun end(why: String)

    object None : PickKeepAlive {
        override fun begin(onCancel: () -> Unit) = Unit

        override fun update(phase: PickPhase) = Unit

        override fun end(why: String) = Unit
    }
}
