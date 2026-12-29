package com.dewijones92.totum.clock

public sealed interface TimerAsk {
    public data object Look : TimerAsk
    public data object Pause : TimerAsk
    public data object GoOn : TimerAsk
    public data class Add(val ms: Long = TimerLengths.MINUTE_MS) : TimerAsk
    public data class SetTo(val leftMs: Long) : TimerAsk
    public data object Again : TimerAsk
}

public data class TimerStep(val timer: ClockTimer, val note: String, val sounds: Boolean = false)

internal object TimerMachine {
    const val SOUNDS_WITHIN_MS: Long = 30 * TimerLengths.MINUTE_MS
    const val ON_TIME_WITHIN_MS: Long = 10 * TimerLengths.SECOND_MS

    fun apply(timer: ClockTimer, ask: TimerAsk, now: Reading): TimerStep {
        val looked = look(timer, now)
        return when (ask) {
            TimerAsk.Look -> looked
            TimerAsk.Pause -> pause(looked, now)
            TimerAsk.GoOn -> goOn(looked, now)
            is TimerAsk.Add -> setTo(looked, looked.timer.leftMs(now) + ask.ms, now)
            is TimerAsk.SetTo -> setTo(looked, ask.leftMs, now)
            TimerAsk.Again -> TimerStep(
                timer.copy(state = TimerState.Running(now, timer.lengthMs, timer.lengthMs)),
                "started again with ${timer.lengthMs}ms",
            )
        }
    }

    private fun look(timer: ClockTimer, now: Reading): TimerStep {
        val state = timer.state as? TimerState.Running ?: return TimerStep(timer, "nothing to look at")
        val lateMs = now.since(state.mark) - state.leftMs
        if (lateMs >= 0) return ended(timer, state, lateMs, now)
        val moved = now.wallMovedSince(state.mark)
        val restarted = !now.sameBoot(state.mark)
        if (moved == 0L && !restarted) return TimerStep(timer, "goes on, ${-lateMs}ms left")
        return TimerStep(
            timer.copy(state = state.copy(mark = now, leftMs = -lateMs)),
            if (restarted) {
                "the phone restarted; counted on by the wall clock, ${-lateMs}ms left"
            } else {
                "the wall clock moved by ${moved}ms; goes on by elapsed time, ${-lateMs}ms left"
            },
        )
    }

    private fun ended(timer: ClockTimer, state: TimerState.Running, lateMs: Long, now: Reading): TimerStep {
        val dueWallMs = now.wallMs - lateMs
        val how = when {
            !now.sameBoot(state.mark) && dueWallMs < now.bootWallMs -> EndedHow.PHONE_WAS_OFF
            lateMs > ON_TIME_WITHIN_MS -> EndedHow.LATE
            else -> EndedHow.ON_TIME
        }
        val sounds = lateMs <= SOUNDS_WITHIN_MS
        return TimerStep(
            timer.copy(state = TimerState.Ended(now, lateMs, how)),
            "ended $how, ${lateMs}ms after it was due; sounds=$sounds",
            sounds,
        )
    }

    private fun pause(looked: TimerStep, now: Reading): TimerStep {
        val state = looked.timer.state as? TimerState.Running
            ?: return looked.copy(note = "not running: ${looked.note}")
        val left = looked.timer.leftMs(now)
        return TimerStep(looked.timer.copy(state = TimerState.Paused(left, state.fullMs)), "paused with ${left}ms left")
    }

    private fun goOn(looked: TimerStep, now: Reading): TimerStep {
        val state = looked.timer.state as? TimerState.Paused
            ?: return looked.copy(note = "not paused: ${looked.note}")
        return TimerStep(
            looked.timer.copy(state = TimerState.Running(now, state.leftMs, state.fullMs)),
            "goes on with ${state.leftMs}ms left",
        )
    }

    private fun setTo(looked: TimerStep, wantedMs: Long, now: Reading): TimerStep {
        val timer = looked.timer
        val left = wantedMs.coerceIn(TimerLengths.SECOND_MS, TimerLengths.LONGEST_MS)
        val full = if (timer.ended) left else maxOf(timer.fullMs, left)
        val state = when (timer.state) {
            is TimerState.Paused -> TimerState.Paused(left, full)
            is TimerState.Running, is TimerState.Ended -> TimerState.Running(now, left, full)
        }
        return TimerStep(timer.copy(state = state), "set to ${left}ms of ${full}ms")
    }
}
