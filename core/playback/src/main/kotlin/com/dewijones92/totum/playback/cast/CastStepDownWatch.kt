package com.dewijones92.totum.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.HandlerTicker
import com.dewijones92.totum.playback.Ticker
import com.dewijones92.totum.playback.cast.CastStallJudge.Kind
import com.dewijones92.totum.playback.namedItemId

@OptIn(markerClass = [UnstableApi::class])
@Suppress("TooManyFunctions")
internal class CastStepDownWatch(
    private val player: Player,
    private val stepDownFor: (String) -> CastStep?,
    private val sentItem: () -> MediaItem? = { null },
    private val judge: CastStallJudge = CastStallJudge(),
    private val ticker: Ticker = HandlerTicker(),
    private val anotherWay: (id: String, then: (sent: String?) -> Unit) -> Unit = { _, then -> then(null) },
    private val lookAtTheSource: (id: String, now: () -> Wanted) -> Unit = { _, _ -> },
    private val leaveItsPieces: (id: String) -> Unit = {},
) : Player.Listener {

    /** Where a person wants the item, and whether playing, by the time that it is asked. */
    data class Wanted(val atMs: Long, val playing: Boolean) {
        fun withANewAddress(id: String, why: String): NearbyRefusal =
            NearbyRefusal(id, why, atMs, mayMoveOn = false, wantsANewAddress = true, isPaused = !playing)
    }

    private data class Asked(val id: String, val positionMs: Long, val playing: Boolean)

    private var standInLogged: String? = null
    private var asked: Asked? = null

    /** Refused, while another way is looked up, which can take seconds. A person can jump or pause meanwhile. */
    private var refusedNow: Asked? = null

    /** The same, while its source is looked at. */
    private var broken: Asked? = null
    private var playedId: String? = null
    private var place: Pair<String, Long>? = null

    private fun currentId(): String? {
        val receiver = player.currentMediaItem
        val id = namedItemId(receiver, sentItem())
        if (receiver != null && receiver.mediaId.isBlank() && id != standInLogged) {
            Diag.log(
                "cast",
                "dewidebug step-down watch: the receiver names nothing; using ${id ?: "no id"}, " +
                    "the item Totum sent [items=${player.mediaItemCount}]",
            )
            standInLogged = id
        }
        return id
    }

    private val tick = object : Runnable {
        override fun run() {
            val id = currentId() ?: return
            when (player.playbackState) {
                Player.STATE_BUFFERING -> {
                    act(id, judge.tick(id, player.currentPosition, player.playWhenReady))
                    ticker.later(this, TICK_MS)
                }
                Player.STATE_READY -> lookWhetherItPlays(id)
                else -> Unit
            }
        }
    }

    override fun onEvents(player: Player, events: Player.Events) = notePlace()

    /** A page says that it is ready while it still opens the film, so only a place that has moved on is playing. */
    private fun noteWhetherItPlayed(id: String) {
        val waits = asked?.takeIf { it.id == id } ?: return
        val at = player.currentPosition
        if (at < waits.positionMs + MOVED_ON_MS) return
        Diag.log("cast", "dewidebug $id plays there: at ${at}ms, sent from ${waits.positionMs}ms")
        asked = null
        playedId = id
    }

    private fun lookWhetherItPlays(id: String) {
        noteWhetherItPlayed(id)
        if (asked?.id == id && player.playWhenReady) ticker.later(tick, TICK_MS)
    }

    private fun nowWaitsFor(id: String) {
        if (id != playedId && id != asked?.id) asked = Asked(id, player.currentPosition, player.playWhenReady)
    }

    /** A receiver that stops with an error can say that it is at 0. */
    private fun notePlace() {
        val at = player.currentPosition.takeIf { it > 0 } ?: return
        val id = currentId() ?: return
        place = id to at
        if (player.playbackState == Player.STATE_READY) noteWhetherItPlayed(id)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        val id = currentId() ?: run {
            if (player.currentMediaItem != null && playbackState == Player.STATE_BUFFERING) {
                Diag.log(
                    "cast",
                    "dewidebug step-down watch: the TV is buffering and nothing names the item, so a freeze " +
                        "here cannot be stepped down [items=${player.mediaItemCount}]",
                )
            }
            return
        }
        when (playbackState) {
            Player.STATE_READY -> {
                nowWaitsFor(id)
                ticker.cancel(tick)
                judge.ready()
                lookWhetherItPlays(id)
            }
            Player.STATE_BUFFERING -> {
                noteWhetherItPlayed(id)
                nowWaitsFor(id)
                act(id, judge.buffering(id, player.currentPosition, player.playWhenReady))
                ticker.cancel(tick)
                ticker.later(tick, TICK_MS)
            }
            else -> ticker.cancel(tick)
        }
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) {
            aPersonChanged { it.copy(positionMs = newPosition.positionMs) }
        }
        moved("position discontinuity (reason $reason)")
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        ticker.cancel(tick)
        val id = namedItemId(mediaItem, sentItem())
        judge.itemChanged(id)
        if (id != playedId) playedId = null
        if (id != null && id != asked?.id) asked = null
        if (id != null && id != refusedNow?.id) refusedNow = null
        if (id != null && id != broken?.id) broken = null
        if (id != null && player.playbackState == Player.STATE_BUFFERING) nowWaitsFor(id)
        moved("item transition (reason $reason)", record = false)
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
            aPersonChanged { it.copy(playing = playWhenReady) }
        }
        moved("play/pause (reason $reason)")
        if (playWhenReady && asked != null && player.playbackState == Player.STATE_READY) {
            ticker.cancel(tick)
            ticker.later(tick, TICK_MS)
        }
    }

    private fun moved(why: String, record: Boolean = true) {
        if (record) judge.moved()
        Diag.log(
            "cast",
            "step-down watch: not counting a buffering as a stall for ${CastStallJudge.GRACE_MS / MS_PER_S}s after " +
                "a $why",
        )
    }

    private fun act(id: String, verdict: CastStallJudge.Verdict) {
        when (verdict.kind) {
            Kind.NOTHING -> Unit
            Kind.NOT_A_STALL, Kind.SAME_STALL, Kind.FIRST_STALL -> Diag.log("cast", verdict.why)
            Kind.STEP_DOWN -> {
                Diag.warn("cast", verdict.why)
                stepDown(id)
            }
        }
    }

    private fun stepDown(id: String) {
        val step = stepDownFor(id) ?: return
        resend(id, step.inWords())
    }

    fun tvDidNotStart(id: String, step: CastStep) {
        if (isStillOn(id, player.currentMediaItem, "the TV did not start it")) resend(id, step.inWords())
    }

    fun phoneFellBehind(id: String) {
        if (isStillOn(id, player.currentMediaItem, "this phone fell behind")) resend(id, "less to convert")
    }

    /** For its sound only. It has played, and so it is not that way that is wrong: refused now, it goes another way. */
    fun sendOnceMore(id: String, plays: Boolean?) {
        if (!isStillOn(id, player.currentMediaItem, "its sound was changed")) return
        playedId = null
        asked = Asked(id, player.currentPosition, plays ?: player.playWhenReady)
        resend(id, "its new sound", plays)
    }

    private fun isStillOn(id: String, held: MediaItem?, what: String): Boolean {
        val current = namedItemId(held, sentItem())
        if (current != id) {
            Diag.log("cast", "dewidebug $id: $what, but the TV is on ${current ?: "nothing"} now; not re-sending")
        }
        return current == id
    }

    /** An error that says nothing of the format, or one on the way. It can be the source, and not the TV. */
    fun broke(why: String) {
        val waits = asked ?: refusedNow
        val id = waits?.id ?: currentId() ?: sentItem()?.mediaId?.ifBlank { null } ?: return
        val atMs = waits?.positionMs ?: player.currentPosition.takeIf { it > 0 }
            ?: place?.takeIf { it.first == id }?.second ?: 0
        val wantsToPlay = waits?.playing ?: player.playWhenReady
        Diag.warn("cast", "dewidebug $id broke off at ${atMs}ms: $why [wantsToPlay=$wantsToPlay]")
        if (wantsToPlay) looksAtTheSource(Asked(id, atMs, playing = true))
    }

    private fun looksAtTheSource(now: Asked) {
        broken = now
        lookAtTheSource(now.id) {
            val latest = broken?.takeIf { it.id == now.id } ?: now
            Wanted(latest.positionMs, latest.playing)
        }
    }

    private fun aPersonChanged(how: (Asked) -> Asked) {
        asked = asked?.let(how)
        refusedNow = refusedNow?.let(how)
        broken = broken?.let(how)
    }

    /** Only an item that has not played yet can be refused: later on it is a fault on the way. */
    fun refused(why: String) {
        if (player.playbackState == Player.STATE_READY) asked?.let { noteWhetherItPlayed(it.id) }
        val refused = asked
        Diag.warn("cast", "dewidebug ${refused?.id ?: "nothing that waits to start"} was refused by the TV: $why")
        if (refused == null) return broke(why)
        asked = null
        refusedNow = refused
        anotherWay(refused.id) { sent ->
            val now = refusedNow?.takeIf { it.id == refused.id } ?: refused
            refusedNow = null
            val held = player.currentMediaItem ?: sentItem()
            when {
                // A pause since then does not take away a new address: with it the item waits, still paused.
                sent == null -> if (refused.playing || now.playing) looksAtTheSource(now)
                isStillOn(now.id, held, "the TV refused it") -> sendAgain(now, sent)
            }
        }
    }

    private fun sendAgain(refused: Asked, sent: String) {
        val held = List(player.mediaItemCount) { player.getMediaItemAt(it) }
        val named = sentItem()
        val items = held.map { if (it.mediaId.isBlank()) named ?: it else it }.ifEmpty { listOfNotNull(named) }
        val index = player.currentMediaItemIndex.takeIf { it in items.indices } ?: 0
        Diag.warn(
            "cast",
            "dewidebug ${refused.id}: sending $sent now, from ${refused.positionMs}ms (playing=${refused.playing})",
        )
        judge.afterStepDown()
        asked = refused
        player.setMediaItems(items, index, refused.positionMs)
        player.playWhenReady = refused.playing
        player.prepare()
    }

    private fun resend(id: String, what: String, plays: Boolean? = null) {
        val index = player.currentMediaItemIndex
        val items = List(player.mediaItemCount) { at ->
            val held = player.getMediaItemAt(at)
            if (at == index && held.mediaId.isBlank()) sentItem() ?: held else held
        }
        val position = player.currentPosition
        val playing = plays ?: player.playWhenReady
        Diag.warn(
            "cast",
            "$id: sending $what; re-sending ${items.size} item(s) from " +
                "index $index at ${position}ms (playWhenReady=$playing)",
        )
        judge.afterStepDown()
        leaveItsPieces(id)
        player.setMediaItems(items, index, position)
        player.playWhenReady = playing
        player.prepare()
    }

    private fun CastStep.inWords(): String =
        (toCodec?.let { "$toText · ${it.name}" } ?: toText) + " instead of ${from.text}"

    private companion object {
        const val TICK_MS = 2_000L
        const val MOVED_ON_MS = 500L
        const val MS_PER_S = 1_000L
    }
}
