package com.dewijones92.totum.data.download

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

internal class ControllableConnectivity(initial: Signal = Signal(online = true, metered = false)) : Connectivity {
    private val signal = MutableStateFlow(initial)

    fun set(next: Signal) {
        signal.value = next
    }

    fun goOffline() = set(signal.value.copy(online = false))

    fun comeBack(metered: Boolean = false) = set(Signal(online = true, metered = metered))

    override fun now(): Signal = signal.value

    override fun changes(): Flow<Signal> = signal
}
