package com.dewijones92.totum.playback

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals

/**
 * The player sending an item back to its start when nobody asked.
 *
 * Media3 does this when a side-loaded subtitle load fails while it is waiting to restart: the
 * subtitle part of the merged source resets to 0 and the merge seeks the video and audio with it,
 * reported only as an internal discontinuity. Report 0.1.597 had it twice in 17 seconds, each half a
 * second after a /api/timedtext load timed out.
 *
 * It also does it as a seek adjustment (ADR 245): a keyframe seek while the video track is off takes
 * its sync points from the side-loaded subtitle part, whose only one is at 0. Reports 0.1.1076 and
 * 0.1.1079 had it seven times, each a resume rewind landing at 0.
 */
internal object UnaskedRewind {
    private const val FROM_AT_LEAST_MS = 5_000L
    private const val TO_AT_MOST_MS = 1_000L

    enum class Kind(val words: String, val counter: String, val why: String) {
        INTERNAL(
            "internal, nobody seeked",
            "internal",
            "a failed side-loaded subtitle load does this",
        ),
        SEEK_ADJUSTMENT(
            "a seek adjusted to the start",
            "seekAdjustment",
            "the seek took its keyframes from a part of the merged source whose only one is at 0, a side-loaded " +
                "subtitle while the video track is off; the item is seekable, so the start was not the real answer",
        ),
    }

    @Suppress("LongParameterList")
    fun kindOf(reason: Int, fromMs: Long, toMs: Long, sameItem: Boolean, live: Boolean, seekable: Boolean): Kind? {
        val samePlayback = sameItem && !live
        val backToTheStart = fromMs >= FROM_AT_LEAST_MS && toMs <= TO_AT_MOST_MS
        if (!samePlayback || !backToTheStart) return null
        return when (reason) {
            Player.DISCONTINUITY_REASON_INTERNAL -> Kind.INTERNAL
            Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT -> Kind.SEEK_ADJUSTMENT.takeIf { seekable }
            else -> null
        }
    }
}

/** Logs every jump in position with its reason, and puts back an [UnaskedRewind] with an exact seek. */
@OptIn(UnstableApi::class)
internal class UnaskedRewindGuard(private val player: () -> ExoPlayer?) : Player.Listener {

    private var lastPutBack: Pair<String, Long>? = null

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        val player = player() ?: return
        if (reason == Player.DISCONTINUITY_REASON_SILENCE_SKIP) return Vitals.add("playback.silenceSkipJumps")
        val sameItem = oldPosition.mediaItemIndex == newPosition.mediaItemIndex &&
            oldPosition.mediaItem?.mediaId == newPosition.mediaItem?.mediaId
        val item = newPosition.mediaItem?.mediaId ?: "nothing"
        val live = player.isCurrentMediaItemLive
        val seekable = player.isCurrentMediaItemSeekable
        Diag.log(
            "playback",
            "position jumped ${oldPosition.positionMs}ms -> ${newPosition.positionMs}ms on $item " +
                "(${reasonName(reason)}${if (sameItem) "" else ", from ${oldPosition.mediaItem?.mediaId}"}) " +
                "[live=$live seekable=$seekable]",
        )
        val kind = UnaskedRewind.kindOf(
            reason,
            oldPosition.positionMs,
            newPosition.positionMs,
            sameItem,
            live,
            seekable,
        ) ?: return
        if (kind == UnaskedRewind.Kind.SEEK_ADJUSTMENT && !firstPutBack(item, oldPosition.positionMs, newPosition)) {
            return
        }
        Vitals.add("playback.unaskedRewinds")
        Vitals.add("playback.unaskedRewinds.${kind.counter}")
        Diag.warn(
            "playback",
            "the player sent $item back to ${newPosition.positionMs}ms by itself from ${oldPosition.positionMs}ms " +
                "(${kind.words}: ${kind.why}) -> putting it back with an exact seek",
        )
        player.seekWith(SeekParameters.EXACT, oldPosition.positionMs)
    }

    private fun firstPutBack(item: String, fromMs: Long, newPosition: Player.PositionInfo): Boolean {
        val putBack = item to fromMs
        if (putBack != lastPutBack) {
            lastPutBack = putBack
            return true
        }
        Vitals.add("playback.unaskedRewindsLeftAfterOnePutBack")
        Diag.warn(
            "playback",
            "the player sent $item back to ${newPosition.positionMs}ms again from ${fromMs}ms " +
                "(${UnaskedRewind.Kind.SEEK_ADJUSTMENT.words}) after it was put back there once with an exact seek " +
                "-> leaving it, so the guard cannot loop",
        )
        return false
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val forgotten = lastPutBack ?: return
        lastPutBack = null
        Diag.log(
            "playback",
            "dewidebug unasked-rewind guard: forgetting that ${forgotten.first} was put back at " +
                "${forgotten.second}ms, the item changed to ${mediaItem?.mediaId ?: "nothing"} (reason $reason)",
        )
    }

    private fun reasonName(reason: Int): String = when (reason) {
        Player.DISCONTINUITY_REASON_AUTO_TRANSITION -> "auto transition"
        Player.DISCONTINUITY_REASON_SEEK -> "seek"
        Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT -> "seek adjustment"
        Player.DISCONTINUITY_REASON_SKIP -> "skip"
        Player.DISCONTINUITY_REASON_REMOVE -> "removed"
        Player.DISCONTINUITY_REASON_INTERNAL -> "internal, nobody asked"
        else -> "reason $reason"
    }
}
