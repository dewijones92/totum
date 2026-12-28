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

    override fun forgetAll(): Unit = kept.clear()
}

public class FakeTvPlayer : TvPlayer {
    override var onChange: () -> Unit = {}

    /** Behind the same lock as [load], so nobody sees half a load: a test acts as soon as it sees any of it. */
    @get:Synchronized
    @set:Synchronized
    public var state: TvPlayerNow = TvPlayerNow()

    @Volatile public var refuses: TvFailure? = null

    public val told: CopyOnWriteArrayList<String> = CopyOnWriteArrayList()

    @Volatile public var lastLoad: TvLoad? = null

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
