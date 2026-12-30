package com.dewijones92.totum.clock

data class TimerNews(val started: Boolean, val lengthMs: Long, val early: Boolean = false)

internal fun newsBetween(before: ClockMemory, after: ClockMemory): List<TimerNews> {
    val goingBefore = before.timers.filterNot { it.ended }.associateBy { it.id }
    val goingNow = after.timers.filterNot { it.ended }.associateBy { it.id }
    val ended = (goingBefore - goingNow.keys).values.map {
        TimerNews(started = false, it.lengthMs, early = after.timer(it.id)?.endedOnItsTime != true)
    }
    return ended + (goingNow - goingBefore.keys).values.map { TimerNews(started = true, it.lengthMs) }
}

private val ClockTimer.endedOnItsTime: Boolean get() = (state as? TimerState.Ended)?.how != EndedHow.EARLY
