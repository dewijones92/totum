package com.dewijones92.totum.clock

public sealed interface TimerAsk {
    public data object Look : TimerAsk
    public data object Pause : TimerAsk
    public data class PauseFor(val ms: Long) : TimerAsk
    public data object GoOn : TimerAsk
    public data class Add(val ms: Long = TimerLengths.MINUTE_MS) : TimerAsk
    public data class Take(val ms: Long = TimerLengths.MINUTE_MS) : TimerAsk
    public data class SetTo(val leftMs: Long) : TimerAsk
    public data object Finish : TimerAsk
    public data object Again : TimerAsk
}

public data class TimerStep(
    val timer: ClockTimer,
    val note: String,
    val sounds: Boolean = false,
    val wentOnByItself: Boolean = false,
)

internal object TimerMachine {

    fun apply(timer: ClockTimer, ask: TimerAsk, now: Reading): TimerStep {
        val looked = look(timer, now)
        return when (ask) {
            TimerAsk.Look -> looked
            TimerAsk.Pause -> pause(looked, now, forMs = null)
            is TimerAsk.PauseFor ->
                pause(looked, now, ask.ms.coerceIn(TimerLengths.SECOND_MS, TimerLengths.LONGEST_MS))
            TimerAsk.GoOn -> goOn(looked, now)
            is TimerAsk.Add -> setTo(looked, looked.timer.leftMs(now) + ask.ms, now)
            is TimerAsk.Take -> take(looked, ask.ms, now)
            is TimerAsk.SetTo -> setTo(looked, ask.leftMs, now)
            TimerAsk.Finish -> finish(looked, now)
            TimerAsk.Again -> TimerStep(
                timer.copy(
                    state = TimerState.Running(now, timer.lengthMs, timer.lengthMs),
                    tally = Tally(),
                    run = timer.run + 1,
                ),
                "started again with ${timer.lengthMs}ms",
            )
        }
    }

    fun pauseWithAll(timer: ClockTimer, now: Reading): TimerStep {
        val looked = look(timer, now)
        return if (looked.timer.running) pause(looked, now, forMs = null, withAll = true) else looked
    }

    fun goOnWithAll(timer: ClockTimer, now: Reading): TimerStep {
        val looked = look(timer, now)
        return if ((looked.timer.state as? TimerState.Paused)?.withAll == true) goOn(looked, now) else looked
    }
}

private fun look(timer: ClockTimer, now: Reading): TimerStep = when (val state = timer.state) {
    is TimerState.Running -> lookAtRunning(timer, state, now)
    is TimerState.Paused -> lookAtPaused(timer, state, now)
    is TimerState.Ended -> TimerStep(timer, "nothing to look at")
}

private fun lookAtRunning(timer: ClockTimer, state: TimerState.Running, now: Reading): TimerStep {
    val lateMs = now.since(state.mark) - state.leftMs
    if (lateMs >= 0) return ended(timer, state, lateMs, now)
    val moved = now.wallMovedSince(state.mark)
    val restarted = !now.sameBoot(state.mark)
    if (moved == 0L && !restarted) return TimerStep(timer, "goes on, ${-lateMs}ms left")
    return TimerStep(
        timer.copy(state = state.copy(mark = now, leftMs = -lateMs), tally = timer.talliedAt(now)),
        if (restarted) {
            "the phone restarted; counted on by the wall clock, ${-lateMs}ms left"
        } else {
            "the wall clock moved by ${moved}ms; goes on by elapsed time, ${-lateMs}ms left"
        },
    )
}

private fun lookAtPaused(timer: ClockTimer, state: TimerState.Paused, now: Reading): TimerStep {
    val since = state.since ?: return TimerStep(timer, "paused, nobody knows since when")
    val waitedMs = now.since(since)
    val afterMs = state.goOnAfterMs
    if (afterMs != null && waitedMs >= afterMs) {
        val goesOnAt = since.later(afterMs)
        val lateMs = waitedMs - afterMs
        val step = look(
            timer.copy(
                state = TimerState.Running(goesOnAt, state.leftMs, state.fullMs),
                tally = timer.tally?.let { it.copy(pausedMs = it.pausedMs + afterMs) },
            ),
            now,
        )
        return step.copy(
            note = "went on by itself after ${afterMs}ms, noticed ${lateMs}ms later; ${step.note}",
            wentOnByItself = !step.timer.ended && lateMs <= SIGN_WITHIN_MS,
        )
    }
    val same = now.sameBoot(since) && now.wallMovedSince(since) == 0L
    return TimerStep(
        if (same) timer else timer.copy(state = state.copy(since = now.later(-waitedMs))),
        "paused for ${waitedMs}ms" + afterMs?.let { ", goes on in ${it - waitedMs}ms" }.orEmpty(),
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
        timer.copy(state = TimerState.Ended(now, lateMs, how), tally = timer.talliedAt(now)),
        "ended $how, ${lateMs}ms after it was due; sounds=$sounds",
        sounds,
    )
}

private fun pause(looked: TimerStep, now: Reading, forMs: Long?, withAll: Boolean = false): TimerStep {
    val timer = looked.timer
    val until = forMs?.let { ", for ${it}ms" }.orEmpty()
    return when (val state = timer.state) {
        is TimerState.Ended -> looked.copy(note = "not running: ${looked.note}")
        is TimerState.Running -> {
            val left = timer.leftMs(now)
            TimerStep(
                timer.copy(
                    state = TimerState.Paused(left, state.fullMs, now, forMs, withAll),
                    tally = timer.talliedAt(now),
                ),
                "paused with ${left}ms left$until",
            )
        }
        is TimerState.Paused -> if (forMs == null && state.goOnAfterMs == null) {
            looked.copy(note = "paused already: ${looked.note}")
        } else {
            val since = state.since ?: now
            val after = forMs?.let { now.since(since) + it }
            TimerStep(
                timer.copy(state = state.copy(since = since, goOnAfterMs = after, withAll = false)),
                "stays paused with ${state.leftMs}ms left$until",
            )
        }
    }
}

private fun goOn(looked: TimerStep, now: Reading): TimerStep {
    val state = looked.timer.state as? TimerState.Paused
        ?: return looked.copy(note = "not paused: ${looked.note}")
    return TimerStep(
        looked.timer.copy(
            state = TimerState.Running(now, state.leftMs, state.fullMs),
            tally = looked.timer.talliedAt(now),
        ),
        "goes on with ${state.leftMs}ms left",
    )
}

private fun take(looked: TimerStep, ms: Long, now: Reading): TimerStep {
    val left = looked.timer.leftMs(now)
    if (left <= LEAST_LEFT_MS) return looked.copy(note = "nothing to take: ${looked.note}")
    return setTo(looked, maxOf(left - ms, LEAST_LEFT_MS), now)
}

private fun setTo(looked: TimerStep, wantedMs: Long, now: Reading): TimerStep {
    val timer = looked.timer
    val left = wantedMs.coerceIn(TimerLengths.SECOND_MS, TimerLengths.LONGEST_MS)
    val full = if (timer.ended) left else maxOf(timer.fullMs, left)
    val changed = when (val state = timer.state) {
        is TimerState.Paused -> timer.copy(state = state.copy(leftMs = left, fullMs = full))
        is TimerState.Running, is TimerState.Ended ->
            timer.copy(state = TimerState.Running(now, left, full), tally = timer.talliedAt(now))
    }
    return TimerStep(changed, "set to ${left}ms of ${full}ms")
}

private fun finish(looked: TimerStep, now: Reading): TimerStep {
    val timer = looked.timer
    if (timer.ended) return looked
    val spare = timer.leftMs(now)
    return TimerStep(
        timer.copy(
            state = TimerState.Ended(now, lateMs = 0, EndedHow.EARLY, spare),
            tally = timer.talliedAt(now),
        ),
        "finished with ${spare}ms to spare",
    )
}

private const val SOUNDS_WITHIN_MS: Long = 30 * TimerLengths.MINUTE_MS
private const val ON_TIME_WITHIN_MS: Long = 10 * TimerLengths.SECOND_MS
private const val SIGN_WITHIN_MS: Long = TimerLengths.MINUTE_MS
private const val LEAST_LEFT_MS: Long = 5 * TimerLengths.SECOND_MS
