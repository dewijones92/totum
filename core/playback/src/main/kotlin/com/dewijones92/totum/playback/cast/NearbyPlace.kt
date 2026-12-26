package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.cast.control.CastReading

internal class NearbyPlace(private val now: () -> Long) {
    var askedMs: Long = 0L
        private set
    private var askedAtMs = 0L
    private var isThere = false
    private var heard: CastReading? = null
    private var firstToldMs: Long? = null
    private var hasMoved = false
    private var playedMs = 0L
    private var playingAtMs: Long? = null

    val tellsNoPlace: Boolean get() = !hasMoved && playedMs > SETTLES_MS

    val lengthMs: Long? get() = heard?.durationMs?.takeIf { it > 0 }

    fun askFor(positionMs: Long) {
        askedMs = positionMs.coerceAtLeast(0L)
        startsNow()
    }

    fun startsNow() {
        askedAtMs = now()
        isThere = false
        heard = null
        firstToldMs = null
        hasMoved = false
        playedMs = 0L
        playingAtMs = null
    }

    fun arrived() {
        askedAtMs = now()
    }

    fun seekTo(positionMs: Long) {
        val before = heard
        askFor(positionMs)
        heard = before?.movedTo(askedMs, askedAtMs)
    }

    fun believes(latest: CastReading): Boolean {
        countWhatPlayed(latest)
        isThere = isThere || latest.positionMs >= askedMs - EARLY_MS || now() - askedAtMs > SETTLES_MS
        if (isThere && latest.playsNow != null) heard = latest
        return isThere
    }

    private fun countWhatPlayed(latest: CastReading) {
        val first = firstToldMs ?: latest.positionMs.also { firstToldMs = it }
        hasMoved = hasMoved || latest.positionMs != first
        playingAtMs?.let { playedMs += (latest.atMs - it).coerceAtLeast(0L) }
        playingAtMs = latest.atMs.takeIf { latest.playing }
    }

    fun movedOnAt(latest: CastReading): Boolean = latest.playing && latest.positionMs > askedMs + MOVED_MS

    fun reachedMs(addedAtMost: Long = FRESH_MS): Long {
        val last = heard ?: return askedMs
        val since = if (last.playing) (now() - last.atMs).coerceIn(0L, addedAtMost) else 0L
        val at = if (tellsNoPlace) askedMs + playedMs else last.positionMs
        return (at + since).coerceAtLeast(0L)
    }

    private companion object {
        const val EARLY_MS = 3_000L
        const val SETTLES_MS = 10_000L
        const val FRESH_MS = 5_000L
        const val MOVED_MS = 2_000L
    }
}

internal class NearbyTries {
    private var hasPlayed = false
    private var failuresInARow = 0

    fun newConnection() {
        hasPlayed = false
        failuresInARow = 0
    }

    fun played() {
        hasPlayed = true
        failuresInARow = 0
    }

    fun failedAndMayMoveOn(wasToPlay: Boolean): Boolean {
        failuresInARow++
        return wasToPlay && hasPlayed && failuresInARow == 1
    }
}

internal class RisingCount {
    private var last: Int? = null

    fun rose(to: Int): Boolean {
        val before = last
        last = to
        return before != null && to > before
    }
}

internal data class NearbyRefusal(
    val mediaId: String,
    val reason: String,
    val atMs: Long,
    val mayMoveOn: Boolean,
)
