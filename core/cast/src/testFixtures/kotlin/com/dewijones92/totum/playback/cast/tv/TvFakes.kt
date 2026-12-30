package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.control.CanPlay
import java.util.concurrent.CopyOnWriteArrayList

public class FakeMemory : TvMemory {
    private val kept = CopyOnWriteArrayList<PairedPhone>()

    override fun phones(): List<PairedPhone> = kept.toList()

    override fun keep(phone: PairedPhone) {
        kept.removeIf { it.id == phone.id }
        kept += phone
    }

    override fun renew(phoneId: String, change: (PairedPhone) -> PairedPhone): Unit =
        kept.replaceAll { if (it.id == phoneId) change(it) else it }

    override fun forget(phoneId: String) {
        kept.removeIf { it.id == phoneId }
    }
}

public class FakeTvPlayer : TvPlayer {
    override var onChange: () -> Unit = {}

    /** This and [lastLoad] wait for a [load] to be whole: a test acts as soon as it sees any of it. */
    public var state: TvPlayerNow = TvPlayerNow()
        get() = synchronized(this) { field }
        set(value) = synchronized(this) { field = value }

    @Volatile public var refuses: TvFailure? = null

    public val told: CopyOnWriteArrayList<String> = CopyOnWriteArrayList()

    public var lastLoad: TvLoad? = null
        get() = synchronized(this) { field }
        set(value) = synchronized(this) { field = value }

    @Volatile public var plays: CanPlay? = null

    public fun becomes(next: TvPlayerNow) {
        state = next
        onChange()
    }

    @Synchronized
    override fun load(load: TvLoad) {
        lastLoad = load
        told += "load ${load.load}"
        state = TvPlayerNow(
            load = load.load,
            positionMs = load.positionMs,
            playing = load.play && refuses == null,
            failure = refuses,
            volumePercent = state.volumePercent,
        )
    }

    override fun play() {
        told += "play"
        state = state.copy(playing = true)
    }

    override fun pause() {
        told += "pause"
        state = state.copy(playing = false)
    }

    override fun seekTo(positionMs: Long) {
        told += "seek $positionMs"
        state = state.copy(positionMs = positionMs)
    }

    override fun rate(rate: Float) {
        told += "rate $rate"
    }

    override fun volume(percent: Int) {
        told += "volume $percent"
        state = state.copy(volumePercent = percent)
    }

    override fun stop() {
        told += "stop"
        state = TvPlayerNow(volumePercent = state.volumePercent)
    }

    override fun now(): TvPlayerNow = state

    override fun canPlay(): CanPlay? = plays
}

public const val TV_ID: String = "tv-for-tests"
