package com.dewijones92.totum.doors

import androidx.annotation.StringRes
import com.dewijones92.totum.R

sealed interface Refusal

enum class ClockSays : Refusal { LOCKED, TOO_MANY_TIMERS, NOTHING_RINGS }

@StringRes
internal fun Refusal.reasonFor(door: AppDoor): Int = when (this) {
    is TurnedAway -> reasonAt(door)
    is Wrong -> reason()
    is ClockSays -> reason()
}

@StringRes
private fun TurnedAway.reasonAt(door: AppDoor): Int = when (this) {
    TurnedAway.NO_DOOR -> R.string.door_why_unknown
    TurnedAway.WRONG_ENTRANCE -> R.string.door_why_wrong_place
    TurnedAway.KID_LOCK -> R.string.door_why_kid_lock
    TurnedAway.SWITCHED_OFF ->
        if (door.entrance == Entrance.TIMERS) R.string.door_why_timers_off else R.string.door_why_steering_off
    TurnedAway.TOO_MANY, TurnedAway.DROPPED -> R.string.door_why_too_often
}

@StringRes
private fun Wrong.reason(): Int = when (this) {
    Wrong.LENGTH -> R.string.door_why_length
    Wrong.TIME -> R.string.door_why_time
    Wrong.MINUTES -> R.string.door_why_minutes
    Wrong.LINK -> R.string.door_why_link
}

@StringRes
private fun ClockSays.reason(): Int = when (this) {
    ClockSays.LOCKED -> R.string.door_why_clock_locked
    ClockSays.TOO_MANY_TIMERS -> R.string.door_why_timers_full
    ClockSays.NOTHING_RINGS -> R.string.door_why_nothing_rings
}
