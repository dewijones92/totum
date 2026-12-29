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

        /** Its error is being looked into already: a device can tell the same one twice. */
        val isSeenTo: Boolean get() = hasTried && !hasPlayed

        fun soughtTo(ms: Long) {
            askedMs = ms
            place.soughtTo(ms)
        }

        fun playsNowFor(reading: CastReading): Boolean {
            if (hasPlayed || !reading.playing || !place.hasMovedAt(reading.positionMs)) return false
            hasPlayed = true
            return true
        }

        fun mayTryAnotherWay(): Boolean =
            (what.ifRefused != null && !hasPlayed && !hasTried).also { if (it) hasTried = true }
    }

    private val lock = Any()
    private val loading = Any()
    private var current: Playing? = null
    private var toStartPaused = false
    private var whyItIsOver: WhyItFailed? = null
    private var endedHandler: (failed: Boolean) -> Unit = {}
    private var lostHandler: (reason: String) -> Unit = {}

    init {
        control.onEnded = ::over
        control.onLost = { reason ->
            synchronized(lock) { current = null }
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

    override val whyFailed: WhyItFailed? get() = synchronized(lock) { whyItIsOver } ?: control.whyFailed

    override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean): Unit =
        load(CastLoad(url, contentType, title, startAtMs, picture))

    override fun load(what: CastLoad) {
        val mine = Playing(what, paused = toStartPaused && control.startsPaused)
        synchronized(lock) {
            whyItIsOver = null
            current = mine
        }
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

    override fun reading(): CastReading? = control.reading()?.also { heard ->
        val begun = synchronized(lock) { current?.takeIf { it.playsNowFor(heard) } }
        begun?.what?.ifItPlays?.invoke(control.cannotPlay)
    }

    override fun stop() {
        synchronized(lock) { current = null }
        control.stop()
    }

    override fun release() {
        synchronized(lock) { current = null }
        control.release()
    }

    private fun over(failed: Boolean) {
        if (failed) reading()
        val why = control.whyFailed
        val isRefusal = failed && SendingLadder.movesARung(why?.reason)
        if (failed && synchronized(lock) { current?.isSeenTo == true }) {
            Diag.log("cast-target", "dewidebug $label: told again that it would not play; the next way is on its way")
            return
        }
        val wouldNot = synchronized(lock) { current?.takeIf { isRefusal && it.mayTryAnotherWay() } }
        if (failed && !isRefusal) {
            Diag.log("cast-target", "dewidebug $label: ${why?.reason} is no refusal, so no other way is tried")
        }
        val brokeOff = if (isRefusal) synchronized(lock) { current?.takeIf { it.what.sourceTrouble != null } } else null
        when {
            wouldNot != null -> runs { goAnotherWay(wouldNot, why) }
            brokeOff != null -> runs { askTheSource(brokeOff, why) }
            else -> endedHandler(failed)
        }
    }

    /** It stopped on the way, so no other way is tried. It can be the source, and then it is not the device's fault. */
    private fun askTheSource(from: Playing, why: WhyItFailed?) {
        val trouble = from.what.sourceTrouble?.invoke()
        val stillWanted = synchronized(lock) {
            (current === from).also { if (it) whyItIsOver = trouble?.after(why) }
        }
        Diag.log(
            "cast-target",
            "dewidebug $label: \"${from.what.title}\" stopped with an error on the way; the source: " +
                "${trouble?.why ?: "answers"} [stillWanted=$stillWanted]",
        )
        if (stillWanted) endedHandler(true)
    }

    private fun goAnotherWay(from: Playing, why: WhyItFailed?) {
        val atMs = synchronized(lock) { from.askedMs }
        Diag.warn(
            "cast-target",
            "dewidebug $label: would not play \"${from.what.title}\" as " +
                "${from.what.file?.kind ?: from.what.contentType} (${why?.inFull ?: "it does not say why"}); " +
                "looking for the next way from ${atMs}ms",
        )
        val answer = from.what.ifRefused?.invoke(atMs)
        val next = (answer as? NextWay.Go)?.let { Playing(it.what, from.paused) }
        val stillWanted = synchronized(lock) {
            (current === from).also { wanted ->
                if (wanted && next != null) current = next.apply { paused = from.paused }
                if (wanted) whyItIsOver = (answer as? NextWay.Over)?.why?.after(why)
            }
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

    private fun WhyItFailed.after(device: WhyItFailed?): WhyItFailed =
        if (device == null) this else copy(why = "$why. ${device.why}", helps = helps.ifBlank { device.helps })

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
