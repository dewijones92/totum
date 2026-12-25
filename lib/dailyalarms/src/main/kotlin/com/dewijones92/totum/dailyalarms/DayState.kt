@file:UseSerializers(InstantSerializer::class, LocalDateSerializer::class, LocalTimeSerializer::class)

package com.dewijones92.totum.dailyalarms

import com.dewijones92.totum.reminders.InstantSerializer
import com.dewijones92.totum.reminders.LocalDateSerializer
import com.dewijones92.totum.reminders.LocalTimeSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

@Serializable
public sealed interface DayState {
    @Serializable
    @SerialName("idle")
    public data object Idle : DayState

    @Serializable
    @SerialName("asking")
    public data class Asking(val date: LocalDate, val asks: Int, val last: Boolean = false) : DayState

    @Serializable
    @SerialName("set")
    public data class Set(
        val date: LocalDate,
        val time: LocalTime,
        /** Set without anyone having chosen it for this day. */
        val byItself: Boolean = false,
    ) : DayState

    @Serializable
    @SerialName("ringing")
    public data class Ringing(
        val date: LocalDate,
        val time: LocalTime,
        val snoozedUntil: Instant? = null,
    ) : DayState

    @Serializable
    @SerialName("snoozed")
    public data class Snoozed(val date: LocalDate, val time: LocalTime, val until: Instant) : DayState

    @Serializable
    @SerialName("reminding")
    public data class Reminding(
        val date: LocalDate,
        val time: LocalTime,
        val nudges: Int,
        val next: Instant?
    ) : DayState

    @Serializable
    @SerialName("done")
    public data class Done(
        val date: LocalDate,
        val outcome: Outcome,
        /** What today would have been, had its time not already gone when a person chose it. */
        val gone: Set? = null,
    ) : DayState
}

@Serializable
public enum class Outcome {
    RANG,
    DECLINED,
    CANCELLED,
    UNANSWERED,
    MISSED,
    ;

    public val skipped: Boolean get() = this == DECLINED || this == CANCELLED || this == UNANSWERED
}

public sealed interface AlarmEvent {
    public data object Tick : AlarmEvent

    public data class Answer(val time: LocalTime) : AlarmEvent

    public data class SetToday(val time: LocalTime) : AlarmEvent

    public data class SetOn(val date: LocalDate, val time: LocalTime) : AlarmEvent

    /** A person changed the alarm: [before] is null for a new one, [movedBy] is what −15, +15 or the clock adds. */
    public data class Edited(val before: DailyAlarm?, val movedBy: Duration? = null) : AlarmEvent

    public data object Decline : AlarmEvent

    public data object Change : AlarmEvent

    public data object Cancel : AlarmEvent

    public data object Snooze : AlarmEvent

    public data object Dismiss : AlarmEvent
}

public sealed interface AlarmEffect {
    public sealed interface Notice : AlarmEffect

    public data class ShowQuestion(
        val alarmId: String,
        val defaultTime: LocalTime,
        val choices: List<LocalTime>,
        val last: Boolean,
        /** The same question with another time: shown in place of the one that is up, without a sound. */
        val quietly: Boolean = false,
    ) : Notice

    public data class HideQuestion(val alarmId: String) : AlarmEffect

    public data class ShowSet(val alarmId: String, val time: LocalTime) : AlarmEffect

    public data class HideSet(val alarmId: String) : AlarmEffect

    public data class Ring(val alarmId: String, val label: String, val time: LocalTime) : AlarmEffect

    public data class StopRinging(val alarmId: String) : AlarmEffect

    public data class Remind(val alarmId: String, val label: String, val time: LocalTime, val nudge: Int) : Notice

    public data class StopReminding(val alarmId: String) : AlarmEffect
}

public data class AlarmResult(
    val state: DayState,
    val effects: List<AlarmEffect>,
    val nextWake: Instant?,
    val notes: List<String>,
)
