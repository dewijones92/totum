package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.ItemShield
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.NoShield
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.Refusal
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.playback.PlaybackProblem
import com.dewijones92.totum.video.videoIdOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class RefusedTap(
    val title: String,
    val reason: Refusal?,
    val videoId: String? = null,
    val problem: PlaybackProblem? = null,
    val item: PlayableItem? = null,
    /** Set when its sound goes on by itself, because this device cannot show its picture. */
    val soundPlays: Boolean = false,
)

data class Starting(val id: MediaItemId, val title: String, val sinceMs: Long)

internal class PlayAttempts(
    private val shield: ItemShield = NoShield,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var last: Refusal? = null
    private val emitted = MutableSharedFlow<RefusedTap>(extraBufferCapacity = BUFFER)
    val taps: SharedFlow<RefusedTap> = emitted.asSharedFlow()
    private val startingNow = MutableStateFlow<Starting?>(null)
    val starting: StateFlow<Starting?> = startingNow.asStateFlow()

    fun begin(item: MediaItem): Starting {
        last = null
        val attempt = Starting(item.id, shield.titleOf(item), now())
        startingNow.value = attempt
        Diag.log("queue", "starting \"${told(item.id, item.title)}\": shown as ⏳ until it plays or fails")
        return attempt
    }

    fun end(attempt: Starting, played: Boolean) {
        if (startingNow.compareAndSet(attempt, null)) {
            Diag.log(
                "queue",
                "\"${told(attempt.id, attempt.title)}\" ${if (played) "started" else "did not start"} " +
                    "${now() - attempt.sinceMs}ms after the tap",
            )
        }
    }

    fun supersededBy(id: MediaItemId) {
        val waiting = startingNow.value ?: return
        if (waiting.id == id) return
        if (startingNow.compareAndSet(waiting, null)) {
            Diag.log(
                "queue",
                "\"${told(waiting.id, waiting.title)}\" no longer shown as starting: ${id.value} took over"
            )
        }
    }

    fun note(reason: Refusal?) {
        last = reason
    }

    /**
     * Keeps why [id] did not start from where it should play. The ways that are tried after that are refused for
     * reasons of their own, and those do not say what is wrong with it.
     */
    fun cameTo(id: MediaItemId, started: Boolean) {
        deadEnd = if (started) null else DeadEnd(id, last)
    }

    fun announce(item: MediaItem) {
        val why = last ?: "it resolved to nothing"
        Diag.warn("queue", "told the user \"${told(item.id, item.title)}\" would not play ($why)")
        emitted.tryEmit(RefusedTap(shield.titleOf(item), last, videoIdOf(item.id)))
    }

    fun announceProblem(
        title: String,
        id: MediaItemId,
        problem: PlaybackProblem,
        item: PlayableItem? = null,
        soundPlays: Boolean = false,
        followedByItself: Boolean = false,
    ) = tell(
        RefusedTap(title, null, videoIdOf(id), problem, item, soundPlays),
        id,
        way = problem.way(soundPlays),
        said = "$problem",
        followedByItself,
    )

    /** Tells that no way to play [item] is left, and answers with why. */
    fun announceNothingLeft(item: MediaItem, followedByItself: Boolean): String {
        val end = deadEnd?.takeIf { it.id == item.id }
        val reason = if (end == null) Refusal.StreamWillNotPlay else end.reason
        val said = reason?.toString() ?: "it resolved to nothing"
        val tap = RefusedTap(shield.titleOf(item), reason, videoIdOf(item.id))
        tell(tap, item.id, way = said, said, followedByItself)
        return said
    }

    private fun tell(tap: RefusedTap, id: MediaItemId, way: String, said: String, followedByItself: Boolean) {
        val title = tap.title
        val what = id to tap.soundPlays
        val sinceLast = lastProblem?.takeIf { (last, _) -> last == what }?.let { (_, at) -> now() - at }
        lastProblem = what to now()
        if (sinceLast != null && sinceLast < DUPLICATE_PROBLEM_MS) {
            Diag.warn(
                "queue",
                "dewidebug not telling the user again that \"${told(id, title)}\" could not play: " +
                    "the same item said so ${sinceLast}ms ago ($said)",
            )
            return
        }
        val outcome = if (tap.soundPlays) "its sound goes on" else "it does not go on"
        if (followedByItself && wasJustTold(way)) {
            Diag.warn(
                "queue",
                "dewidebug not telling the user that \"${told(id, title)}\" could not play ($said), $outcome: it " +
                    "followed by itself, and an item before it said the same",
            )
            return
        }
        toldWays[way] = now()
        Diag.warn("queue", "told the user \"${told(id, title)}\" could not play ($said), $outcome")
        emitted.tryEmit(tap)
    }

    private fun wasJustTold(way: String): Boolean =
        toldWays[way]?.let { at -> now() - at < SAME_WAY_MS } == true

    /** What makes two items fail in the same way: the kind of file, not its size or its title. */
    private fun PlaybackProblem.way(soundPlays: Boolean): String = when (this) {
        is PlaybackProblem.CannotDecode -> "$track $format stopped=$decoderStopped"
        is PlaybackProblem.NoDecoderForSound -> "$errorName $format instead=$instead"
        is PlaybackProblem.Failed, is PlaybackProblem.NoTrackList -> errorName
    } + " soundPlays=$soundPlays"

    /** A title that is cut would not be known to the redactor as the name of a karaoke song. */
    private fun told(id: MediaItemId, title: String) = KaraokeIds.toldName(id.value, title).take(TITLE_CHARS)

    private data class DeadEnd(val id: MediaItemId, val reason: Refusal?)

    private var deadEnd: DeadEnd? = null

    private var lastProblem: Pair<Pair<MediaItemId, Boolean>, Long>? = null

    /** The ways in which an item failed that were told, and when each was told last. */
    private val toldWays = mutableMapOf<String, Long>()

    private companion object {
        const val BUFFER = 4
        const val DUPLICATE_PROBLEM_MS = 1_000L
        const val SAME_WAY_MS = 600_000L
        const val TITLE_CHARS = 60
    }
}
