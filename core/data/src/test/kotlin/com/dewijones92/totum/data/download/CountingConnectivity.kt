package com.dewijones92.totum.data.download

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import java.util.concurrent.atomic.AtomicInteger

internal class CountingConnectivity(initial: Signal = Signal(online = true, metered = false)) : Connectivity {
    private val signal = MutableStateFlow(initial)
    private val open = AtomicInteger()
    private val everOpened = AtomicInteger()

    @Volatile
    var peakOpen: Int = 0
        private set

    val opened: Int get() = everOpened.get()

    fun goOffline() {
        signal.value = signal.value.copy(online = false)
    }

    fun comeBack(metered: Boolean = false) {
        signal.value = Signal(online = true, metered = metered)
    }

    override fun now(): Signal = signal.value

    override fun changes(): Flow<Signal> = signal
        .onStart {
            everOpened.incrementAndGet()
            val now = open.incrementAndGet()
            if (now > peakOpen) peakOpen = now
        }
        .onCompletion { open.decrementAndGet() }
}
