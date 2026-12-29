package com.dewijones92.totum.doors

import androidx.annotation.StringRes
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import kotlinx.serialization.Serializable

enum class TurnedAway(val note: String, @StringRes val words: Int?) : Refusal {
    NO_DOOR("there is no such door", null),
    WRONG_ENTRANCE("it came by an entrance that is not this door's", null),
    KID_LOCK("the kid lock is on", R.string.door_kid_lock),
    SWITCHED_OFF("its switch in Settings is off", R.string.door_switched_off),
    TOO_MANY("too many in a minute", null),
    DROPPED("too many in a minute, which was told already", null),
}

class DoorKeeper(private val nowMs: () -> Long) {
    private val answered = AppDoor.entries.associateWith { ArrayDeque<Long>() }
    private val strays = ArrayDeque<Long>()
    private var dropped = 0
    private var toldAtMs: Long? = null

    val droppedSoFar: Int get() = synchronized(this) { dropped }

    fun turnsAway(door: AppDoor?, entrance: String?, kidLocked: Boolean, choices: DoorChoices): TurnedAway? = when {
        door == null -> strayed(TurnedAway.NO_DOOR)
        entrance?.substringAfterLast('.') != door.entrance.entry -> strayed(TurnedAway.WRONG_ENTRANCE)
        else -> tooOften(door) ?: when {
            kidLocked -> TurnedAway.KID_LOCK
            !choices.allow(door) -> TurnedAway.SWITCHED_OFF
            else -> null
        }
    }

    private fun strayed(why: TurnedAway): TurnedAway = synchronized(this) {
        val now = nowMs()
        strays.removeAll { now - it >= MINUTE_MS }
        if (strays.size >= MOST_STRAYS) return drop(now, why.note)
        strays.addLast(now)
        why
    }

    private fun drop(now: Long, last: String): TurnedAway {
        dropped++
        if (toldAtMs?.let { now - it < MINUTE_MS } == true) return TurnedAway.DROPPED
        toldAtMs = now
        Diag.warn(TAG, "dewidebug knocks dropped so far: $dropped, the last one: $last")
        return TurnedAway.TOO_MANY
    }

    private fun tooOften(door: AppDoor): TurnedAway? = synchronized(this) {
        val now = nowMs()
        answered.values.forEach { times -> times.removeAll { now - it >= MINUTE_MS } }
        val mine = answered.getValue(door)
        if (mine.size >= MOST_FOR_A_DOOR || answered.values.sumOf { it.size } >= MOST_FOR_ALL) {
            return drop(now, "on $door")
        }
        mine.addLast(now)
        null
    }

    companion object {
        const val TAG = "doors"
        const val MOST_FOR_A_DOOR = 10
        const val MOST_FOR_ALL = 30
        const val MOST_STRAYS = 3
        private const val MINUTE_MS = 60_000L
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
