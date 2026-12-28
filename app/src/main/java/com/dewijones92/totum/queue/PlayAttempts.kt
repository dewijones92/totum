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
    val listen: PlayableItem? = null,
    val item: PlayableItem? = null,
    /** Set when its sound plays instead, from a copy at home this tall, whose picture this device cannot show. */
    val soundOfHeight: Int? = null,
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

    fun announce(item: MediaItem) {
        val why = last ?: "it resolved to nothing"
        Diag.warn("queue", "told the user \"${told(item.id, item.title)}\" would not play ($why)")
        emitted.tryEmit(RefusedTap(shield.titleOf(item), last, videoIdOf(item.id)))
    }

    fun announceProblem(
        title: String,
        id: MediaItemId,
        problem: PlaybackProblem,
        listen: PlayableItem?,
        item: PlayableItem? = null,
        soundOfHeight: Int? = null,
    ) {
        val sinceLast = lastProblem?.takeIf { (lastId, _) -> lastId == id }?.let { (_, at) -> now() - at }
        lastProblem = id to now()
        if (sinceLast != null && sinceLast < DUPLICATE_PROBLEM_MS) {
            Diag.warn(
                "queue",
                "dewidebug not telling the user again that \"${told(id, title)}\" could not play: " +
                    "the same item said so ${sinceLast}ms ago ($problem)",
            )
            return
        }
        Diag.warn(
            "queue",
            "told the user \"${told(id, title)}\" could not play ($problem), " +
                when {
                    soundOfHeight != null -> "its sound plays from the ${soundOfHeight}p copy at home"
                    listen != null -> "offering 🎧 Listen"
                    else -> "no Listen offered"
                },
        )
        emitted.tryEmit(RefusedTap(title, null, videoIdOf(id), problem, listen, item, soundOfHeight))
    }

    /** A title that is cut would not be known to the redactor as the name of a karaoke song. */
    private fun told(id: MediaItemId, title: String) = KaraokeIds.toldName(id.value, title).take(TITLE_CHARS)

    private var lastProblem: Pair<MediaItemId, Long>? = null

    private companion object {
        const val BUFFER = 4
        const val DUPLICATE_PROBLEM_MS = 1_000L
        const val TITLE_CHARS = 60
    }
}
