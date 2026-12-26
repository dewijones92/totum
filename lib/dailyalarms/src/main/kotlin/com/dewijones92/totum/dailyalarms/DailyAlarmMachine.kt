package com.dewijones92.totum.dailyalarms

import com.dewijones92.totum.dailyalarms.DayState.Asking
import com.dewijones92.totum.dailyalarms.DayState.Done
import com.dewijones92.totum.dailyalarms.DayState.Idle
import com.dewijones92.totum.dailyalarms.DayState.Reminding
import com.dewijones92.totum.dailyalarms.DayState.Ringing
import com.dewijones92.totum.dailyalarms.DayState.Set
import com.dewijones92.totum.dailyalarms.DayState.Snoozed
import com.dewijones92.totum.reminders.nextOccurrence
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

public object DailyAlarmMachine {
    private val LATE_RING_GRACE: Duration = Duration.ofMinutes(30)
    private val RING_CHECK: Duration = Duration.ofMinutes(1)

    public fun apply(
        alarm: DailyAlarm,
        state: DayState,
        event: AlarmEvent,
        now: Instant,
        zone: ZoneId,
        sounding: Boolean = false,
    ): AlarmResult = Run(alarm, now, zone, sounding).handle(state, event)

    public fun stillShown(alarm: DailyAlarm, state: DayState): AlarmEffect.Notice? = when (state) {
        is Asking -> question(alarm, state)
        is Reminding -> if (state.next == null) remind(alarm, state) else null
        Idle, is Set, is Ringing, is Snoozed, is Done -> null
    }

    private fun question(alarm: DailyAlarm, state: Asking) = AlarmEffect.ShowQuestion(
        alarm.id,
        alarm.timeOn(state.date.dayOfWeek),
        alarm.choices,
        last = state.last || alarm.asksOnce,
    )

    private fun remind(alarm: DailyAlarm, state: Reminding) =
        AlarmEffect.Remind(alarm.id, alarm.label, state.time, state.nudges)

    @Suppress("TooManyFunctions")
    private class Run(
        private val alarm: DailyAlarm,
        private val now: Instant,
        private val zone: ZoneId,
        private val sounding: Boolean,
    ) {
        private val effects = mutableListOf<AlarmEffect>()
        private val notes = mutableListOf<String>()
        private val today: LocalDate = now.atZone(zone).toLocalDate()
        private val id = alarm.id
        private val grace: Duration = if (alarm.isReminder) {
            Duration.ofMinutes(alarm.snoozeMinutes.toLong() * DailyAlarm.REMINDER_NUDGES)
        } else {
            LATE_RING_GRACE
        }

        fun handle(state: DayState, event: AlarmEvent): AlarmResult {
            if (!alarm.enabled) return disabled(state)
            val current = rolledOver(state)
            val next = when (event) {
                AlarmEvent.Tick -> tick(current)
                is AlarmEvent.Answer -> answer(current, event.time)
                is AlarmEvent.SetToday -> setToday(current, event.time)
                is AlarmEvent.SetOn -> setOn(current, event.date, event.time)
                is AlarmEvent.Edited -> edited(current, event)
                AlarmEvent.Decline -> decline(current)
                AlarmEvent.Change -> change(current)
                AlarmEvent.Cancel -> cancel(current)
                AlarmEvent.Snooze -> snooze(current)
                AlarmEvent.Dismiss -> dismiss(current)
            }
            return AlarmResult(next, effects, nextWake(next), notes)
        }

        private fun disabled(state: DayState): AlarmResult {
            when (state) {
                Idle, is Done -> Unit
                is Ringing, is Snoozed -> effects += AlarmEffect.StopRinging(id)
                is Reminding -> effects += AlarmEffect.StopReminding(id)
                is Asking, is Set -> {
                    effects += AlarmEffect.HideQuestion(id)
                    effects += AlarmEffect.HideSet(id)
                }
            }
            notes += "disabled: sleeping (was $state)"
            return AlarmResult(Idle, effects, null, notes)
        }

        private fun rolledOver(state: DayState): DayState = when (state) {
            is Asking -> rolledOverAsking(state)
            is Set -> rolledOverSet(state)
            is Done -> if (state.date < today) Idle else state
            is Reminding -> rolledOverReminding(state)
            is Ringing -> if (sounding) state else rolledOverRing(state, state.date, state.time, dueOf(state))
            is Snoozed -> rolledOverRing(state, state.date, state.time, state.until)
            Idle -> state
        }

        private fun rolledOverSet(state: Set): DayState {
            if (state.date >= today || alarm.isOneOff) return state
            val due = on(state.date, state.time)
            if (!alarm.isReminder && !tooLate(due)) return state
            effects += AlarmEffect.HideSet(id)
            return Idle.also { noteMissed(state.date, state.time, due) }
        }

        private fun rolledOverRing(state: DayState, date: LocalDate, time: LocalTime, due: Instant): DayState {
            if (date >= today || alarm.isOneOff || !tooLate(due)) return state
            return Idle.also { noteMissed(date, time, due) }
        }

        private fun rolledOverAsking(state: Asking): DayState {
            if (state.date >= today && alarm.asksOn(state.date.dayOfWeek)) return state
            effects += AlarmEffect.HideQuestion(id)
            if (state.date >= today) notes += "no longer asks (a reminder, or rings before its first ask): put away"
            return Idle
        }

        private fun rolledOverReminding(state: Reminding): DayState {
            if (state.date >= today && alarm.isReminder) return state
            effects += AlarmEffect.StopReminding(id)
            notes += "reminder from ${state.date} put away after ${state.nudges} nudge(s), never marked done"
            return Idle
        }

        private fun tick(state: DayState): DayState = when (state) {
            Idle -> startOfDay()
            is Asking -> askAgain(state)
            is Set -> ringIfDue(state)
            is Ringing -> if (sounding) state else ringAgain(state)
            is Snoozed -> ringAfterSnooze(state)
            is Reminding -> nudgeIfDue(state)
            is Done -> state
        }

        private fun startOfDay(): DayState {
            if (alarm.isOneOff) return Idle
            val day = today.dayOfWeek
            if (day !in alarm.days || now.isBefore(on(today, alarm.dayStartsAt(day)))) return Idle
            if (!alarm.asksOn(today.dayOfWeek)) {
                val time = alarm.timeOn(today.dayOfWeek)
                notes += if (alarm.isReminder) {
                    "reminder: no question, set for $time"
                } else {
                    "rings at $time, before its first ask at ${alarm.askAt}: set without asking"
                }
                effects += AlarmEffect.ShowSet(id, time)
                return ringIfDue(Set(today, time, byItself = true))
            }
            if (pastLastAsk() || !now.isBefore(ringAt(today))) {
                notes += "started after the last ask: no alarm today"
                return Done(today, Outcome.UNANSWERED)
            }
            return ask(Asking(today, asks = 1))
        }

        private fun askAgain(state: Asking): DayState = when {
            !now.isBefore(ringAt(state.date)) -> {
                effects += AlarmEffect.HideQuestion(id)
                notes += "unanswered by ${alarm.timeOn(state.date.dayOfWeek)}: no alarm today"
                Done(state.date, Outcome.UNANSWERED)
            }
            state.last || alarm.asksOnce -> state
            now.isBefore(nextAsk(state)) -> state
            !now.isBefore(on(state.date, alarm.lastAskAt)) -> ask(state.copy(asks = state.asks + 1, last = true))
            else -> ask(state.copy(asks = state.asks + 1))
        }

        private fun pastLastAsk(): Boolean = !alarm.asksOnce && !now.isBefore(on(today, alarm.lastAskAt))

        private fun ask(state: Asking): Asking {
            effects += question(alarm, state)
            notes += "ask ${state.asks}${if (state.last || alarm.asksOnce) " (last)" else ""}"
            return state
        }

        private fun setToday(state: DayState, time: LocalTime): DayState = when (state) {
            is Ringing, is Snoozed, is Reminding -> state.also { notes += "set today ignored while $state" }
            Idle, is Asking, is Set, is Done -> {
                notes += "set from the page (was $state)"
                setFor(state, today, time)
            }
        }

        private fun setOn(state: DayState, date: LocalDate, time: LocalTime): DayState {
            val set = setFor(state, date, time)
            if (set !is Set || set === state) return set
            notes += "set for $date (was $state)"
            when (state) {
                is Ringing, is Snoozed -> effects += AlarmEffect.StopRinging(id)
                is Reminding -> effects += AlarmEffect.StopReminding(id)
                Idle, is Asking, is Set, is Done -> Unit
            }
            return set
        }

        private fun edited(state: DayState, event: AlarmEvent.Edited): DayState {
            val next = editedToday(state, event)
            if (event.before != null && next is Asking && next == state) questionStaysUp(event.before, next)
            return next
        }

        private fun questionStaysUp(before: DailyAlarm, state: Asking) {
            val was = question(before, state)
            val shown = question(alarm, state)
            if (was.defaultTime == shown.defaultTime && was.last == shown.last) return
            effects += shown.copy(quietly = true)
            notes += "the question that is up now says ${shown.defaultTime} (was ${was.defaultTime}), without a sound"
        }

        private fun editedToday(state: DayState, event: AlarmEvent.Edited): DayState {
            if (alarm.isOneOff) return tick(state)
            val day = today.dayOfWeek
            val before = event.before
            val was = before != null && before.enabled && day in before.days
            val isOn = day in alarm.days
            return when {
                isOn && !was -> switchedOnToday(state)
                was && !isOn -> switchedOffToday(state)
                before != null && before.timeOn(day) != alarm.timeOn(day) ->
                    retimedToday(state, before.timeOn(day), event.movedBy)
                else -> tick(state)
            }
        }

        private fun switchedOnToday(state: DayState): DayState {
            if (state != Idle) return tick(state)
            val asks = alarm.asksOn(today.dayOfWeek)
            val set = Set(today, alarm.timeOn(today.dayOfWeek), byItself = true)
            val due = on(set.date, set.time)
            return when {
                !now.isBefore(due) && (asks || tooLate(due)) -> alreadyGone(set)
                asks && pastLastAsk() -> {
                    notes += "made or switched on after its last ask at ${alarm.lastAskAt}: set for ${set.time} " +
                        "without asking"
                    effects += AlarmEffect.ShowSet(id, set.time)
                    set
                }
                else -> tick(state)
            }
        }

        private fun switchedOffToday(state: DayState): DayState = when {
            state is Set && state.date == today && state.byItself -> {
                effects += AlarmEffect.HideSet(id)
                notes += "its day was switched off, and nobody had chosen it for today: today's ${state.time} ends"
                Idle
            }
            state is Asking -> {
                effects += AlarmEffect.HideQuestion(id)
                notes += "its day was switched off: the question is put away"
                Idle
            }
            state is Done && state.gone?.byItself == true -> {
                notes += "its day was switched off: today's ${state.gone.time} had gone, and no new time brings it back"
                Idle
            }
            else -> tick(state).also { notes += "its day was switched off; today stays $state" }
        }

        private fun retimedToday(state: DayState, old: LocalTime, movedBy: Duration?): DayState {
            val new = Set(today, alarm.timeOn(today.dayOfWeek), byItself = true)
            val set = ((state as? Done)?.gone ?: state as? Set)?.takeIf { it.date == today }
            val unsettled = (state == Idle || state is Asking) && today.dayOfWeek in alarm.days
            return when {
                set != null && movedBy != null -> movedToday(state, set.copy(time = set.time.plus(movedBy)))
                set != null && set.time == old -> movedToday(state, set.copy(time = new.time))
                set != null -> tick(state).also { notes += "today was moved by hand to ${set.time}: it stays there" }
                unsettled && !on(new.date, new.time).isAfter(now) -> {
                    if (state is Asking) effects += AlarmEffect.HideQuestion(id)
                    alreadyGone(new)
                }
                else -> tick(state)
            }
        }

        private fun movedToday(state: DayState, to: Set): DayState {
            if (state is Set) effects += AlarmEffect.HideSet(id)
            if (!on(to.date, to.time).isAfter(now)) return alreadyGone(to)
            val stillToAsk = alarm.asksOn(today.dayOfWeek) && !pastLastAsk()
            if (state is Done && to.byItself && stillToAsk) return tick(Idle)
            effects += AlarmEffect.ShowSet(id, to.time)
            notes += "today moves with it, to ${to.time}"
            return to
        }

        private fun alreadyGone(set: Set): DayState {
            notes += "${set.time} has already gone: nothing today"
            return Done(today, Outcome.CANCELLED, gone = set)
        }

        private fun answer(state: DayState, time: LocalTime): DayState {
            val date = when {
                state is Asking -> state.date
                state is Set -> state.date
                state is Done && state.outcome.skipped ->
                    state.date.also { notes += "set after all (was ${state.outcome})" }
                else -> return state.also { notes += "answer ignored in $state" }
            }
            return setFor(state, date, time)
        }

        private fun setFor(state: DayState, date: LocalDate, time: LocalTime): DayState {
            if (!on(date, time).isAfter(now)) return state.also { notes += "answer refused: $time has already gone" }
            if (state is Set) effects += AlarmEffect.HideSet(id) else effects += AlarmEffect.HideQuestion(id)
            effects += AlarmEffect.ShowSet(id, time)
            notes += "set for $time"
            return Set(date, time)
        }

        private fun decline(state: DayState): DayState = when (state) {
            is Asking -> Done(state.date, Outcome.DECLINED).also {
                effects += AlarmEffect.HideQuestion(id)
                notes += "declined: no alarm today"
            }
            Idle -> Done(today, Outcome.DECLINED).also { notes += "declined before the question: no alarm today" }
            else -> state.also { notes += "decline ignored in $state" }
        }

        private fun change(state: DayState): DayState = when {
            alarm.isOneOff -> state.also { notes += "change ignored: a one-off alarm is changed from its page" }
            alarm.isReminder -> state.also { notes += "change ignored: a reminder never asks" }
            state is Set -> {
                effects += AlarmEffect.HideSet(id)
                ask(Asking(state.date, asks = 1))
            }
            else -> state.also { notes += "change ignored in $state" }
        }

        private fun cancel(state: DayState): DayState = when (state) {
            is Set -> Done(state.date, Outcome.CANCELLED).also {
                effects += AlarmEffect.HideSet(id)
                notes += "cancelled"
            }
            else -> state.also { notes += "cancel ignored in $state" }
        }

        private fun ringIfDue(state: Set): DayState {
            val due = on(state.date, state.time)
            if (now.isBefore(due)) return state
            effects += AlarmEffect.HideSet(id)
            return if (tooLate(due)) missed(state.date, state.time, due) else ring(state.date, state.time)
        }

        private fun ringAfterSnooze(state: Snoozed): DayState = when {
            now.isBefore(state.until) -> state
            tooLate(state.until) -> missed(state.date, state.time, state.until)
            else -> ring(state.date, state.time, snoozedUntil = state.until)
        }

        private fun ringAgain(state: Ringing): DayState {
            val due = dueOf(state)
            if (now.isBefore(due)) {
                notes += "was ringing for ${state.time}, but the clock now says $now: waiting for $due"
                return state.snoozedUntil?.let { Snoozed(state.date, state.time, it) } ?: Set(state.date, state.time)
            }
            if (tooLate(due)) return missed(state.date, state.time, due)
            notes += "recovered: it was ringing, but nothing was sounding (the phone or Totum had stopped)"
            return ring(state.date, state.time, state.snoozedUntil)
        }

        private fun ring(date: LocalDate, time: LocalTime, snoozedUntil: Instant? = null): DayState {
            if (alarm.isReminder) return nudge(Reminding(date, time, nudges = 0, next = null))
            effects += AlarmEffect.Ring(id, alarm.label, time)
            notes += "ringing for $time"
            return Ringing(date, time, snoozedUntil)
        }

        private fun missed(date: LocalDate, time: LocalTime, due: Instant): DayState {
            noteMissed(date, time, due)
            return Done(if (alarm.isOneOff) today else date, Outcome.MISSED)
        }

        private fun noteMissed(date: LocalDate, time: LocalTime, due: Instant) {
            val late = Duration.between(due, now).toMinutes()
            notes += "missed: $time on $date was due at $due and it is now $now, $late min late"
        }

        private fun dueOf(state: Ringing): Instant = state.snoozedUntil ?: on(state.date, state.time)

        private fun tooLate(due: Instant): Boolean = !now.isBefore(due + grace)

        private fun nudgeIfDue(state: Reminding): DayState {
            val due = state.next ?: return state
            return if (now.isBefore(due)) state else nudge(state)
        }

        private fun nudge(state: Reminding): Reminding {
            val nudges = minOf(state.nudges + 1, DailyAlarm.REMINDER_NUDGES)
            effects += AlarmEffect.Remind(id, alarm.label, state.time, nudges)
            val next = if (nudges < DailyAlarm.REMINDER_NUDGES) now + nagGap() else null
            notes += "reminding for ${state.time}: nudge $nudges of ${DailyAlarm.REMINDER_NUDGES}, " +
                "next=${next ?: "none"}"
            return state.copy(nudges = nudges, next = next)
        }

        private fun nagGap(): Duration = Duration.ofMinutes(alarm.snoozeMinutes.toLong())

        private fun snooze(state: DayState): DayState = when (state) {
            is Ringing -> {
                effects += AlarmEffect.StopRinging(id)
                val until = now + Duration.ofMinutes(alarm.snoozeMinutes.toLong())
                notes += "snoozed until $until"
                Snoozed(state.date, state.time, until)
            }
            is Reminding -> {
                effects += AlarmEffect.StopReminding(id)
                val until = now + nagGap()
                notes += "reminder snoozed until $until"
                state.copy(next = until)
            }
            else -> state.also { notes += "snooze ignored in $state" }
        }

        private fun dismiss(state: DayState): DayState = when (state) {
            is Ringing -> dismissed(state.date)
            is Snoozed -> dismissed(state.date)
            is Reminding -> {
                effects += AlarmEffect.StopReminding(id)
                notes += "reminder done after ${state.nudges} nudge(s)"
                Done(state.date, Outcome.RANG)
            }
            else -> state.also { notes += "dismiss ignored in $state" }
        }

        private fun dismissed(date: LocalDate): DayState {
            effects += AlarmEffect.StopRinging(id)
            notes += if (date < today) "dismissed: it was $date's alarm, today's is still to come" else "dismissed"
            return Done(date, Outcome.RANG)
        }

        private fun nextWake(state: DayState): Instant? = when (state) {
            Idle -> if (todayHasStarted()) now else nextDay()
            is Done -> if (state.date < today && todayHasStarted()) now else nextDay()
            is Asking -> nextWakeWhileAsking(state)
            is Set -> on(state.date, state.time)
            is Ringing -> if (tooLate(dueOf(state))) nextDay() else now + RING_CHECK
            is Snoozed -> state.until
            is Reminding -> state.next ?: nextDay()
        }

        private fun todayHasStarted(): Boolean {
            val day = today.dayOfWeek
            return !alarm.isOneOff && day in alarm.days && !now.isBefore(on(today, alarm.dayStartsAt(day)))
        }

        private fun nextDay(): Instant? =
            if (alarm.isOneOff) null else nextOccurrence(alarm.days, alarm::dayStartsAt, now, zone)

        private fun nextWakeWhileAsking(state: Asking): Instant {
            val ring = ringAt(state.date)
            return if (state.last || alarm.asksOnce) ring else minOf(nextAsk(state), ring)
        }

        private fun nextAsk(state: Asking): Instant {
            val hourly = on(state.date, alarm.askAt) + Duration.ofMinutes(alarm.reaskMinutes.toLong() * state.asks)
            return minOf(hourly, on(state.date, alarm.lastAskAt))
        }

        private fun ringAt(date: LocalDate): Instant = on(date, alarm.timeOn(date.dayOfWeek))

        private fun on(date: LocalDate, time: LocalTime): Instant = date.atTime(time).atZone(zone).toInstant()
    }
}
