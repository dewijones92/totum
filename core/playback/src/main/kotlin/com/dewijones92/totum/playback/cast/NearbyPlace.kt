package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.KEPT_PLACE_HOLDS_MS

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
    private var ourClockTold = false
    private var isKeptPlace = true
    private var keptLengthMs: Long? = null

    var isHeld = false
        private set

    val hasPlayedByOurClock: Boolean get() = !hasMoved && playedMs > SETTLES_MS

    val hasBegun: Boolean get() = hasMoved || hasPlayedByOurClock

    private val tellsNoPlace: Boolean
        get() = !hasMoved && (playedMs > SETTLES_MS || isShortOfWhatWasAsked(firstToldMs))

    val lengthMs: Long? get() = (heard?.durationMs ?: keptLengthMs)?.takeIf { it > 0 }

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
        ourClockTold = false
        isKeptPlace = true
        isHeld = false
        keptLengthMs = null
    }

    fun arrived() {
        askedAtMs = now()
    }

    fun seekTo(positionMs: Long) {
        val before = heard
        askFor(positionMs)
        isKeptPlace = false
        heard = before?.movedTo(askedMs, askedAtMs)
    }

    fun believed(latest: CastReading): CastReading? {
        countWhatPlayed(latest)
        val hasWaited = now() - askedAtMs > SETTLES_MS
        val holds = isKeptPlace && hasMoved && playedMs <= KEPT_PLACE_HOLDS_MS
        isThere = isThere || !isShortOfWhatWasAsked(latest.positionMs) || hasWaited && hasMoved && !holds
        if (!isThere && !hasWaited) return null
        val wasHeld = isHeld
        isHeld = !isThere && hasMoved
        if (isHeld) return keptOver(latest, isNews = !wasHeld)
        val there = if (tellsNoPlace) byOurClock(latest) else latest
        if (there.playsNow != null) heard = there
        return there
    }

    private fun keptOver(latest: CastReading, isNews: Boolean): CastReading {
        if (isNews) {
            Diag.log(
                CastControlBridge.TAG,
                "dewidebug nearby: the device plays at ${latest.positionMs}ms and was to start at ${askedMs}ms, so " +
                    "that place is kept until it gets there, a jump is made, or it has played " +
                    "${KEPT_PLACE_HOLDS_MS}ms [playedMs=$playedMs]",
            )
        }
        heard = null
        keptLengthMs = latest.durationMs
        return latest.movedTo(askedMs, latest.atMs)
    }

    private fun byOurClock(latest: CastReading): CastReading {
        if (!ourClockTold) {
            Diag.log(
                CastControlBridge.TAG,
                "dewidebug nearby: the device says ${latest.positionMs}ms all the time, so the phone's own clock " +
                    "counts [askedMs=$askedMs playedMs=$playedMs]",
            )
        }
        ourClockTold = true
        return latest.movedTo(askedMs + playedMs, latest.atMs)
    }

    private fun isShortOfWhatWasAsked(toldMs: Long?): Boolean = toldMs != null && toldMs < askedMs - EARLY_MS

    private fun countWhatPlayed(latest: CastReading) {
        if (!latest.isOwnGuess) {
            val first = firstToldMs ?: latest.positionMs.also { firstToldMs = it }
            hasMoved = hasMoved || latest.positionMs != first
        }
        playingAtMs?.let { playedMs += (latest.atMs - it).coerceAtLeast(0L) }
        playingAtMs = latest.atMs.takeIf { latest.playing }
    }

    fun movedOnAt(latest: CastReading): Boolean =
        !tellsNoPlace && !latest.isOwnGuess && latest.playing && latest.positionMs > askedMs + MOVED_MS

    fun reachedMs(addedAtMost: Long = FRESH_MS): Long {
        val last = heard ?: return askedMs
        val since = (now() - last.atMs).coerceIn(0L, addedAtMost)
        return last.positionAt(last.atMs + since).coerceAtLeast(0L)
    }

    private companion object {
        const val EARLY_MS = 3_000L
        const val SETTLES_MS = 10_000L
        const val FRESH_MS = 5_000L
        const val MOVED_MS = 2_000L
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
    val fileIsGone: Boolean = false,
    val wantsANewAddress: Boolean = false,
)
