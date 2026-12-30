package com.dewijones92.totum.playback.cast

import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Comes
import com.dewijones92.totum.domain.sending.NewChoice
import com.dewijones92.totum.playback.HandlerTicker
import com.dewijones92.totum.playback.Ticker

/** What plays on another device than the phone. [leftMs] is null where the length is not known. */
internal data class PlaysThere(
    val mediaId: String,
    val wantsToPlay: Boolean,
    val isPlaying: Boolean,
    val leftMs: Long?,
) {
    /** A device needs some seconds to begin again, so nothing would be gained by it. */
    val isNearlyOver: Boolean get() = leftMs != null && leftMs < HeardAtOnce.NEAR_ITS_END_MS
}

/** That device, and how it comes to a choice that was made after it had its pieces. */
internal class PlaysAndHolds(
    val plays: PlaysThere,
    /**
     * It keeps the item and fetches the sound of it anew. Null for one that goes on with the pieces it has. With other
     * silences cut every place on its clock moves, so for those it is sent again all the same.
     */
    val fetchAgain: ((why: String) -> Unit)?,
    /** The item is sent again from its place, and plays as before unless told otherwise. */
    val sendAgain: (plays: Boolean?) -> Unit,
)

/**
 * A choice that is made while an item plays on another device is heard or seen there at once, and not from the next
 * item on (ADR 351). It compares what is wanted now with what the pieces in the hands of the device were made
 * with, once nothing was changed for [QUIET_MS]. So a choice that was taken back sends nothing.
 *
 * All of it runs on the main thread. The phone's own player hears every change by itself, so for that [there] is null.
 */
internal class HeardAtOnce(
    private val held: WhatIsHeld,
    private val there: () -> PlaysAndHolds?,
    private val sendings: (mediaId: String) -> SendingRecorder?,
    private val ticker: Ticker = HandlerTicker(),
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    /** What is to be done about something there that is not the wanted one any more. */
    private sealed interface Next {
        val change: WhatChanged
        val comes: Comes

        data class FetchedAgain(override val change: WhatChanged) : Next {
            override val comes = Comes.ON_ITS_WAY
        }
        data class SentAgain(override val change: WhatChanged) : Next {
            override val comes = Comes.ON_ITS_WAY
        }
        data class WhenItPlaysOn(override val change: WhatChanged) : Next {
            override val comes = Comes.WHEN_IT_PLAYS_ON
        }
        data class WithTheNextItem(override val change: WhatChanged) : Next {
            override val comes = Comes.WITH_THE_NEXT_ITEM
        }
    }

    /** The new choice was sent, and is not heard or seen yet. Each connection to a device has a [card] of its own. */
    private class Waits(val mediaId: String, val change: WhatChanged, val sinceMs: Long, val card: SendingRecorder?) {
        var givenAfterMs: Long? = null
        var hasStopped = false
    }

    private var said: Pair<String, Comes>? = null
    private var lastSent: Waits? = null

    /** The item for which something was chosen while it was being sent, so what it got may be the old choice. */
    private var choseMeanwhile: String? = null

    /** Null too once the device was let go or lost: another one that gets the same item has nothing to do with it. */
    private val waits: Waits? get() = lastSent?.takeIf { sendings(it.mediaId) === it.card }

    /** The device is told to play while it is sent the item, and that play must not send it again. */
    private var isSending = false
    private val look = Runnable { there()?.let { act(it, nextFor(it), "nothing changed for ${QUIET_MS}ms") } }
    private val late = Runnable(::tooLate)

    fun changed(why: String) {
        val device = there() ?: return
        val id = device.plays.mediaId
        judge(device, why)
        if (waits?.mediaId == id || held.of(id) == Held.NotYet) choseMeanwhile = id
    }

    private fun judge(device: PlaysAndHolds, why: String) {
        val id = device.plays.mediaId
        val next = nextFor(device)
        choseMeanwhile = null
        Diag.log("cast", "dewidebug $id: $why while it plays there: ${next ?: "nothing to do"} [has=${held.of(id)}]")
        if (next != null) say(id, next.comes, next.change) else if (waits?.mediaId != id) say(id, null)
        ticker.cancel(look)
        ticker.later(look, QUIET_MS)
    }

    /** True when the item is sent again instead, and plays from there on. */
    fun beforeItPlays(): Boolean {
        if (isSending) return false
        val device = there()?.takeUnless { it.plays.wantsToPlay } ?: return false
        val next = nextFor(device) as? Next.WhenItPlaysOn ?: return false
        ticker.cancel(look)
        send(device, next.change, "it plays on", plays = true)
        return true
    }

    fun newPieceGiven(mediaId: String) {
        val waiting = waits?.takeIf { it.mediaId == mediaId && it.givenAfterMs == null } ?: return
        waiting.givenAfterMs = now() - waiting.sinceMs
        settle()
    }

    /** The state of the device that plays has changed. */
    fun playerSays() {
        val device = there()
        val id = device?.plays?.mediaId
        said?.first?.takeIf { it != id }?.let { say(it, null) }
        val waiting = waits
        when {
            waiting != null -> if (waiting.mediaId == id) settle() else forget()
            device == null -> Unit
            said?.second == Comes.WHEN_IT_PLAYS_ON -> if (device.plays.wantsToPlay) {
                ticker.cancel(look)
                look.run()
            }
            said?.second == Comes.WITH_THE_NEXT_ITEM ->
                if (!device.plays.isNearlyOver) judge(device, "there is time enough for it again")
            choseMeanwhile == id && held.of(device.plays.mediaId) != Held.NotYet ->
                judge(device, "something was chosen while it was being opened")
        }
    }

    private fun nextFor(device: PlaysAndHolds): Next? {
        val plays = device.plays
        val has = held.of(plays.mediaId)
        val made = when (has) {
            is Held.MadeHere -> has.made
            is Held.MadeAtHome -> has.made
            is Held.AsItIs -> held.wantedNow(plays.mediaId).copy(caption = has.caption)
            Held.NotYet -> return null
        }
        val change = made.changedTo(held.wantedNow(plays.mediaId)) ?: return null
        return when {
            plays.isNearlyOver -> Next.WithTheNextItem(change)
            device.fetchAgain != null && has is Held.MadeHere && !change.silences -> Next.FetchedAgain(change)
            !plays.wantsToPlay -> Next.WhenItPlaysOn(change)
            else -> Next.SentAgain(change)
        }
    }

    private fun act(device: PlaysAndHolds, next: Next?, why: String) {
        val id = device.plays.mediaId
        when (next) {
            null -> if (waits == null) say(id, null)
            is Next.FetchedAgain -> {
                startWaiting(id, next.change)
                held.renew(id)
                device.fetchAgain?.invoke(why)
            }
            is Next.SentAgain -> send(device, next.change, why, plays = null)
            is Next.WhenItPlaysOn, is Next.WithTheNextItem -> {
                say(id, next.comes, next.change)
                Diag.log("cast", "dewidebug $id: the new choice is not sent now: $next [left=${device.plays.leftMs}ms]")
            }
        }
    }

    private fun send(device: PlaysAndHolds, change: WhatChanged, why: String, plays: Boolean?) {
        val id = device.plays.mediaId
        Diag.log("cast", "dewidebug $id: sent again, because $why [$change wanted=${held.wantedNow(id)}]")
        startWaiting(id, change)
        if (held.of(id) is Held.MadeHere) held.sameAgain(id)
        isSending = true
        try {
            device.sendAgain(plays)
        } finally {
            isSending = false
        }
    }

    private fun startWaiting(id: String, change: WhatChanged) {
        lastSent = Waits(id, change, now(), sendings(id))
        choseMeanwhile = null
        say(id, Comes.ON_ITS_WAY, change)
        ticker.cancel(late)
        ticker.later(late, TOO_LATE_MS)
    }

    /** What is not made here is not seen here to be fetched either. Then it only stops and plays again. */
    private val Waits.isSeen: Boolean get() = held.of(mediaId).let { it is Held.MadeHere || it == Held.NotYet }

    private fun settle() {
        val waiting = waits ?: return
        val plays = there()?.plays ?: return
        if (!plays.isPlaying) waiting.hasStopped = true
        if (said?.second == Comes.ON_ITS_WAY) say(waiting.mediaId, Comes.ON_ITS_WAY, waiting.change)
        val hasIt = waiting.givenAfterMs != null || !waiting.isSeen && waiting.hasStopped
        if (hasIt && (plays.isPlaying || !plays.wantsToPlay)) isHeard(waiting)
    }

    /** Silences and captions are settled when it is opened, so what was chosen after that is compared once more. */
    private fun isHeard(waiting: Waits) {
        Diag.log(
            "cast",
            "dewidebug ${waiting.mediaId}: the new choice is there ${now() - waiting.sinceMs}ms after it was sent " +
                "[first new piece after ${waiting.givenAfterMs ?: "?"}ms]",
        )
        forget()
        val device = there()?.takeIf { it.plays.mediaId == choseMeanwhile }
        if (device == null) say(waiting.mediaId, null) else judge(device, "something was chosen while it was sent")
    }

    private fun tooLate() {
        val waiting = waits ?: return
        val plays = there()?.plays
        if (!waiting.isSeen && plays?.isPlaying == true) return isHeard(waiting)
        Diag.warn(
            "cast",
            "dewidebug ${waiting.mediaId}: the new choice is still not there after ${TOO_LATE_MS}ms " +
                "[first new piece after ${waiting.givenAfterMs ?: "?"}ms, now=$plays]",
        )
        say(waiting.mediaId, Comes.NOT_TAKEN, waiting.change)
    }

    private fun forget() {
        lastSent = null
        ticker.cancel(late)
    }

    private fun say(id: String, comes: Comes?, change: WhatChanged? = null) {
        said = comes?.let { id to it }
        val news = comes?.let {
            NewChoice(
                it,
                boost = change?.boost == true,
                silences = change?.silences == true,
                captions = change?.captions == true,
            )
        }
        sendings(id)?.about(id) { copy(newChoice = news) }
    }

    companion object {
        /** Several taps in a row are one change. */
        const val QUIET_MS = 700L

        const val NEAR_ITS_END_MS = 8_000L

        /** As long as a device may wait for one piece. */
        const val TOO_LATE_MS = 45_000L
    }
}

@UnstableApi
internal fun HeardAtOnce.follow(player: TimeMappedCastPlayer) {
    player.beforeItPlays = ::beforeItPlays
    player.addListener(
        object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = playerSays()
        },
    )
}
