package com.dewijones92.totum.doors

import androidx.annotation.StringRes
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import kotlinx.serialization.Serializable

enum class TurnedAway(val note: String, @StringRes val words: Int?) {
    WRONG_ENTRANCE("it came by an entrance that is not this door's", null),
    KID_LOCK("the kid lock is on", R.string.door_kid_lock),
    SWITCHED_OFF("its switch in Settings is off", R.string.door_switched_off),
    TOO_MANY("too many in a minute", null),
}

class DoorKeeper(private val nowMs: () -> Long) {
    private val answered = AppDoor.entries.associateWith { ArrayDeque<Long>() }
    private var dropped = 0

    val droppedSoFar: Int get() = synchronized(this) { dropped }

    fun turnsAway(door: AppDoor, entrance: String?, kidLocked: Boolean, choices: DoorChoices): TurnedAway? = when {
        entrance?.substringAfterLast('.') != door.entrance.entry -> TurnedAway.WRONG_ENTRANCE
        isOneTooMany(door) -> TurnedAway.TOO_MANY
        kidLocked -> TurnedAway.KID_LOCK
        !choices.allow(door) -> TurnedAway.SWITCHED_OFF
        else -> null
    }

    private fun isOneTooMany(door: AppDoor): Boolean = synchronized(this) {
        val now = nowMs()
        answered.values.forEach { times -> times.removeAll { now - it >= MINUTE_MS } }
        val mine = answered.getValue(door)
        if (mine.size >= MOST_FOR_A_DOOR || answered.values.sumOf { it.size } >= MOST_FOR_ALL) {
            dropped++
            if (dropped % DROPS_A_LINE == 1) Diag.warn(TAG, "dewidebug knocks dropped so far: $dropped, now on $door")
            return true
        }
        mine.addLast(now)
        false
    }

    companion object {
        const val TAG = "doors"
        const val MOST_FOR_A_DOOR = 10
        const val MOST_FOR_ALL = 30
        private const val MINUTE_MS = 60_000L
        private const val DROPS_A_LINE = 100
    }
}

@Serializable
data class DoorChoices(
    val timers: Boolean = true,
    val steering: Boolean = false,
    val timerNews: Boolean = false,
) {
    fun allow(door: AppDoor): Boolean = when (door.entrance) {
        Entrance.TIMERS -> timers
        Entrance.STEERING -> steering
        Entrance.OPEN, Entrance.ALARMS, Entrance.MAIN -> true
    }
}
