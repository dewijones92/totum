package com.dewijones92.totum.clock

interface ClockStore {
    fun load(): ClockMemory

    fun save(memory: ClockMemory)
}

data class ClockScene(
    val memory: ClockMemory,
    val now: Reading,
    val sounding: Set<String>,
    val locked: Boolean,
)

interface ClockPorts {
    fun now(): Reading

    fun lookAgainAt(elapsedMs: Long?)

    fun show(scene: ClockScene)

    fun sound(): Boolean

    fun hush()

    fun softSign(timerId: String) = Unit

    fun tellOthers(news: TimerNews) = Unit
}

class InMemoryClockStore(private var memory: ClockMemory = ClockMemory()) : ClockStore {
    override fun load(): ClockMemory = memory

    override fun save(memory: ClockMemory) {
        this.memory = memory
    }
}

object NoClockPorts : ClockPorts {
    override fun now(): Reading = Reading(boot = 0, elapsedMs = System.nanoTime() / NANOS, System.currentTimeMillis())

    override fun lookAgainAt(elapsedMs: Long?) = Unit

    override fun show(scene: ClockScene) = Unit

    override fun sound(): Boolean = true

    override fun hush() = Unit

    private const val NANOS = 1_000_000L
}
