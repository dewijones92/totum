package com.dewijones92.totum.clock

internal const val MINUTE = TimerLengths.MINUTE_MS
internal const val NOON = 1_800_000_000_000L

internal fun at(elapsedMs: Long, wallMs: Long = NOON + elapsedMs, boot: Int = 7) = Reading(boot, elapsedMs, wallMs)

internal fun afterARestart(wallMs: Long, upForMs: Long) = Reading(8, upForMs, wallMs)

internal class Clock(var memory: ClockMemory = ClockMemory(), var now: Reading = at(MINUTE)) {
    lateinit var last: ClockStep

    fun tell(event: ClockEvent, now: Reading = this.now): ClockStep {
        this.now = now
        last = ClockMachine.apply(memory, event, now)
        memory = last.memory
        return last
    }

    fun start(id: String, minutes: Int) = tell(ClockEvent.StartNew(id, Face(id), minutes * MINUTE))

    fun ask(id: String, ask: TimerAsk, now: Reading = this.now) = tell(ClockEvent.Timer(id, ask), now)

    fun wait(ms: Long) = tell(ClockEvent.Look, now.copy(elapsedMs = now.elapsedMs + ms, wallMs = now.wallMs + ms))

    fun timer(id: String) = requireNotNull(memory.timer(id)) { "no timer $id in $memory" }

    fun left(id: String) = timer(id).leftMs(now)
}
