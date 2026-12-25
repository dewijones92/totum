package com.dewijones92.totum.playback

import android.os.SystemClock
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Drops video for audio when the phone falls off Wi-Fi onto mobile data, and says so.
 *
 * Dewi, 2026-08-04: *"if the phone is playing video but then there is suddenly no wifi, a
 * notification appears saying 'hey we have switched to listening only mode'"*.
 *
 * The saving is the point and it is large: measured on a torrent, 15.2 MB/min for the whole stream
 * against 2.1 for the audio alone. Walking out of the house with a video playing otherwise spends
 * mobile data at eight times the rate, silently, until the bill says so.
 *
 * Nothing here knows about pillars. Whether the audio-only route is a YouTube audio stream or an
 * HLS playlist the home server remuxed is [sound]'s business — this decides *when*, which
 * is the same question for both.
 *
 * **Hysteresis is the whole risk.** A connection bouncing between Wi-Fi and mobile — a lift, a
 * train, the end of the drive — would otherwise thrash a re-prepare every few seconds and stutter
 * playback continuously. So metered has to HOLD for [holdMs] before anything happens, which turns
 * the flapping case into a no-op rather than the worst experience in the app. The hold is time measured
 * from the first look that saw mobile data, not a count of looks: until 2026-12-24 the first look counted
 * as a whole interval, so three looks passed for 15 seconds after little more than 10.
 *
 * It samples on a clock rather than collecting a flow, for the same reason [StallWatchdog] does:
 * connectivity is a level, not an event, and the interesting case is a state that persists.
 *
 * @param metered whether the active connection charges by the byte (mobile, hotspot).
 * @param playingVideoId the item playing WITH VIDEO, or null when there is nothing to downgrade —
 *   already audio, paused, or stopped.
 * @param playsFromThisPhone whether an item's bytes come off the phone's own storage. Such a play costs
 *   no mobile data, so its picture is never taken away, not even over the daily limit.
 * @param sound how to go to sound. A switch that fails does not use up the stretch's one switch, and it is tried again,
 *   each wait twice the last, because every try may ask YouTube or the home server again.
 * @param announce tells the person what happened, and how to undo it.
 * @param now milliseconds on a clock that only goes forward, whatever the time of day is changed to.
 */
internal class MeteredAudioSwitch(
    private val metered: () -> Boolean,
    private val playingVideoId: () -> MediaItemId?,
    private val playsFromThisPhone: (MediaItemId) -> Boolean,
    private val sound: Sound,
    private val announce: (MediaItemId) -> Unit,
    private val scope: CoroutineScope,
    private val checkEveryMs: Long = CHECK_MS,
    private val holdMs: Long = HOLD_MS,
    private val overLimit: () -> Boolean = { false },
    private val announceOverLimit: (MediaItemId) -> Unit = {},
    private val now: () -> Long = SystemClock::uptimeMillis,
) {
    /** When a look first saw mobile data on this stretch of it, or null on Wi-Fi. */
    private var meteredSince: Long? = null

    /**
     * The item that used up the one switch of this stretch of mobile data: a switch to sound worked, or its picture was
     * put back by hand after a try that failed. Null before either.
     *
     * Once per stretch, not once per item: report 20261017T082929 had the picture put back on by hand
     * and the very next video switched to audio again, because the stretch had long passed the hold.
     * Cleared when Wi-Fi returns, so the next trip off it switches again.
     */
    private var settled: MediaItemId? = null

    private var failing: Failing? = null

    private var lastStoodDown: Pair<MediaItemId, String>? = null

    fun start() {
        Diag.log("data", "watching for a drop onto mobile data (hold ${holdMs}ms before switching)")
        scope.launch {
            while (true) {
                delay(checkEveryMs)
                consider()
            }
        }
    }

    private suspend fun consider() {
        if (!metered()) {
            mobileDataHasEnded()
            return
        }
        val lookedAt = now()
        val meteredForMs = lookedAt - (meteredSince ?: lookedAt.also { meteredSince = it })
        if (meteredForMs < holdMs) return

        val id = playingVideoId() ?: return
        // Before [settled] is set, so a file does not use up this stretch's one switch.
        if (playsFromThisPhone(id)) {
            standDown(id, "it plays from a file on this phone, which costs no data")
            return
        }
        val limited = overLimit()
        settled?.takeUnless { limited }?.let { first ->
            if (id != first) {
                standDown(id, "the picture was put back by hand on this stretch, at or after ${first.value}")
            }
            return
        }
        val before = failing
        when {
            before == null -> {
                Diag.log(
                    "data",
                    "${id.value} has been on mobile data ${meteredForMs}ms — switching to audio only " +
                        "[dailyLimitReached=$limited]",
                )
                trySwitching(id, limited, null)
            }
            !limited && !sound.isChosen() -> leaveThePictureAlone(id, before)
            lookedAt >= before.nextTryAt -> trySwitching(id, limited, before)
        }
    }

    private fun mobileDataHasEnded() {
        // Back on Wi-Fi. Deliberately does NOT switch video back on: the screen lighting up
        // with video nobody asked for is worse than staying where you are, and the person can
        // choose it in one tap. Dewi's call, 2026-08-04.
        if (meteredSince != null) Diag.log("data", "back on unmetered network — the switch is re-armed")
        failing?.let { Diag.log("data", "mobile data ended before a switch to audio worked [failedTries=${it.tries}]") }
        meteredSince = null
        failing = null
        settled = null
        lastStoodDown = null
    }

    private suspend fun trySwitching(id: MediaItemId, limited: Boolean, before: Failing?) {
        if (!sound.switchTo()) {
            tryAgainLater(id, before)
            return
        }
        settled = id
        failing = null
        if (before != null) Diag.log("data", "${id.value} is switched to audio at last [failedTries=${before.tries}]")
        if (limited) announceOverLimit(id) else announce(id)
    }

    private fun tryAgainLater(id: MediaItemId, before: Failing?) {
        val waitMs = before?.let { (it.waitMs * 2).coerceAtMost(LONGEST_WAIT_MS) } ?: checkEveryMs
        failing = Failing(tries = (before?.tries ?: 0) + 1, waitMs = waitMs, nextTryAt = now() + waitMs)
        // Said out loud: a failed switch leaves video running on mobile data, which is the
        // opposite of what was intended and would otherwise be invisible.
        if (before == null) {
            Diag.warn(
                "data",
                "${id.value} could not be switched to audio — it is still using video data; it will be tried again",
            )
        }
    }

    private fun leaveThePictureAlone(id: MediaItemId, before: Failing) {
        failing = null
        settled = id
        Diag.log("data", "${id.value} keeps its picture, put back by hand [failedTries=${before.tries}]")
    }

    /**
     * @param switchTo re-plays the current item as audio from where it is, and makes sound the chosen mode. False when
     *   it did not work and the picture is still playing.
     * @param isChosen whether sound is the chosen mode. A try leaves it chosen even when it fails, so a picture with
     *   anything else chosen was put back by hand.
     */
    class Sound(val switchTo: suspend () -> Boolean, val isChosen: () -> Boolean)

    private class Failing(val tries: Int, val waitMs: Long, val nextTryAt: Long)

    /** Said once per item and reason, not on every tick. */
    private fun standDown(id: MediaItemId, why: String) {
        if (lastStoodDown == id to why) return
        lastStoodDown = id to why
        Diag.log("data", "${id.value} plays video on mobile data: not switching, $why")
    }

    private companion object {
        const val CHECK_MS = 5_000L
        const val LONGEST_WAIT_MS = 60_000L

        /**
         * How long mobile data has to hold before acting. Long enough that a lift, a tunnel or the
         * end of the drive never triggers it; short enough that a real journey is caught in the
         * first few hundred kilobytes rather than the first few megabytes.
         */
        const val HOLD_MS = 15_000L
    }
}
