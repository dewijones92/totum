package com.dewijones92.totum.playback.cast.control

import com.dewijones92.totum.common.Diag
import kotlin.concurrent.thread

@Suppress("TooManyFunctions")
public class OriginalFirst(
    private val label: String,
    private val control: CastControl,
    private val runs: (() -> Unit) -> Unit = { work -> thread(name = "another-way", isDaemon = true) { work() } },
) : CastControl by control {

    private class Playing(val what: CastLoad, var paused: Boolean) {
        var askedMs: Long = what.startAtMs
            private set
        private val place = MovedOn().apply { soughtTo(askedMs) }
        private var hasPlayed = false
        private var hasTried = false

        fun soughtTo(ms: Long) {
            askedMs = ms
            place.soughtTo(ms)
        }

        fun heard(reading: CastReading) {
            if (reading.playing && place.hasMovedAt(reading.positionMs)) hasPlayed = true
        }

        fun mayTryAnotherWay(): Boolean =
            (what.ifRefused != null && !hasPlayed && !hasTried).also { if (it) hasTried = true }
    }

    private val lock = Any()
    private val loading = Any()
    private val refused = mutableSetOf<FileKind>()
    private var current: Playing? = null
    private var toStartPaused = false
    private var endedHandler: (failed: Boolean) -> Unit = {}
    private var lostHandler: (reason: String) -> Unit = {}

    init {
        control.onEnded = ::over
        control.onLost = { reason ->
            forget()
            lostHandler(reason)
        }
    }

    override var onEnded: (failed: Boolean) -> Unit
        get() = endedHandler
        set(value) {
            endedHandler = value
        }

    override var onLost: (reason: String) -> Unit
        get() = lostHandler
        set(value) {
            lostHandler = value
        }

    override var startsPaused: Boolean
        get() = control.startsPaused
        set(value) {
            toStartPaused = value
            control.startsPaused = value
        }

    override fun takes(file: FileKind): TakesFile =
        if (synchronized(lock) { file in refused }) TakesFile.No(NoOriginal.REFUSED_BEFORE) else control.takes(file)

    override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean): Unit =
        load(CastLoad(url, contentType, title, startAtMs, picture))

    override fun load(what: CastLoad) {
        val mine = Playing(what, paused = toStartPaused && control.startsPaused)
        synchronized(lock) { current = mine }
        loadIfWanted(mine)
    }

    override fun pause(paused: Boolean) {
        synchronized(lock) { current?.paused = paused }
        control.pause(paused)
    }

    override fun seek(positionMs: Long) {
        synchronized(lock) { current?.soughtTo(positionMs) }
        control.seek(positionMs)
    }

    override fun reading(): CastReading? =
        control.reading()?.also { heard -> synchronized(lock) { current?.heard(heard) } }

    override fun stop() {
        synchronized(lock) { current = null }
        control.stop()
    }

    override fun release() {
        forget()
        control.release()
    }

    private fun forget() = synchronized(lock) {
        current = null
        refused.clear()
    }

    private fun over(failed: Boolean) {
        if (failed) reading()
        val wouldNot = synchronized(lock) { current?.takeIf { failed && it.mayTryAnotherWay() } }
        if (wouldNot == null) endedHandler(failed) else runs { goAnotherWay(wouldNot) }
    }

    private fun goAnotherWay(from: Playing) {
        val atMs = synchronized(lock) { from.askedMs }
        val kind = from.what.file?.kind
        Diag.warn(
            "cast-target",
            "dewidebug $label: would not play the original of \"${from.what.title}\" ($kind); trying the other way " +
                "once from ${atMs}ms",
        )
        val instead = from.what.ifRefused?.invoke(atMs)
        val next = instead?.let { Playing(it.what, from.paused) }
        val stillWanted = synchronized(lock) {
            if (instead?.theDeviceWouldNot == true && kind != null && current === from) refused += kind
            (current === from).also { if (it && next != null) current = next.apply { paused = from.paused } }
        }
        when {
            !stillWanted -> Diag.log("cast-target", "dewidebug $label: something newer was asked for since")
            next == null -> endedHandler(true)
            else -> {
                if (synchronized(lock) { from.askedMs } != atMs) next.soughtTo(from.askedMs)
                loadIfWanted(next)
                catchUp(next)
            }
        }
    }

    private fun loadIfWanted(mine: Playing) = synchronized(loading) {
        val pausedNow = synchronized(lock) { mine.paused.takeIf { current === mine } } ?: return@synchronized
        control.startsPaused = pausedNow
        control.load(mine.what)
    }

    private fun catchUp(next: Playing) {
        val now = synchronized(lock) { current }
        if (now == null) control.stop()
        if (now !== next) return
        if (next.askedMs != next.what.startAtMs) control.seek(next.askedMs)
        if (next.paused != control.startsPaused) control.pause(next.paused)
    }
}
