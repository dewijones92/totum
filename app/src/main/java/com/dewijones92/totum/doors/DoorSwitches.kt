package com.dewijones92.totum.doors

import com.dewijones92.totum.clock.TimerNews
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

interface DoorPorts {
    fun load(): DoorChoices

    fun save(choices: DoorChoices)

    fun set(entrance: Entrance, open: Boolean)

    fun announce(news: TimerNews)
}

object NoDoorPorts : DoorPorts {
    override fun load(): DoorChoices = DoorChoices()

    override fun save(choices: DoorChoices) = Unit

    override fun set(entrance: Entrance, open: Boolean) = Unit

    override fun announce(news: TimerNews) = Unit
}

class DoorSwitches(private val ports: DoorPorts) {
    private val held = MutableStateFlow(ports.load())

    val choices: StateFlow<DoorChoices> = held.asStateFlow()

    fun start(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) { tellAndroid() }
    }

    fun choose(next: DoorChoices, why: String) {
        Diag.log(DoorKeeper.TAG, "dewidebug what other apps may do: ${held.value} -> $next, $why")
        held.value = next
        ports.save(next)
        tellAndroid()
    }

    fun tellOthers(news: TimerNews) {
        if (held.value.timerNews) ports.announce(news)
    }

    @Synchronized
    private fun tellAndroid() {
        ports.set(Entrance.TIMERS, held.value.timers)
        ports.set(Entrance.STEERING, held.value.steering)
    }
}
