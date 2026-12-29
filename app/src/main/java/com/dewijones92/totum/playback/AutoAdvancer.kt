package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.Listening
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.word
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch

/**
 * Starts the next item when one finishes — off the UI's lifecycle, so it works with the
 * screen off.
 *
 * This used to live in a composable's `LaunchedEffect`, reading playback state through
 * `collectAsStateWithLifecycle()`. That collection **stops when the activity is stopped**, so
 * with the phone in a pocket the composition never saw the end and the decision was simply
 * never made. A real report caught it exactly: a video ended at 14:39:09 with sixty items
 * queued, and the advance decision was not reached until 14:46:13 — seven minutes later, when
 * the app came back to the foreground. The 30-second activity snapshots kept arriving
 * throughout, because they run on a plain coroutine; only the advance was frozen.
 *
 * The same class of bug as playback work on `rememberCoroutineScope()`: logic that must
 * outlive the UI, hosted by the UI. Anything the user expects to keep happening in their
 * pocket belongs on an application-lifetime scope.
 *
 * **It has no memory, and that is the design.** It used to watch `PlaybackState` — a level
 * signal that re-emits on every position tick and drops values equal to the last — so it had to
 * reconstruct the edge itself: dedupe the transition, ignore the first state as a baseline, and
 * remember which ends it had already acted on. That last field is what broke autoplay on
 * 2026-08-01: it held one item id for the life of the process, so an item played a second time
 * was refused citing an end three hours old, and the queue stopped. Reading
 * [PlaybackEvent.Ended] instead removes the reconstruction and every guard that went with it —
 * an event arrives once, when it happens, so acting on each one is correct with nothing
 * remembered and nothing left to go stale. See [PlaybackEvent].
 *
 * @param whenQueueEmpty tried when the queue has nothing playable left — the related-video
 *   fallback. Suspending and app-scoped, so it is not tied to a screen either.
 */
internal class AutoAdvancer(
    private val events: Flow<PlaybackEvent>,
    private val advance: suspend () -> Boolean,
    private val whenQueueEmpty: suspend () -> Unit,
    private val isEnabled: () -> Boolean,
    private val scope: CoroutineScope,
    private val repeat: () -> RepeatMode = { RepeatMode.OFF },
    private val replay: suspend () -> Boolean = { false },
    private val fromTheTop: suspend () -> Boolean = { false },
    private val restartGroup: suspend (MediaItemId) -> Boolean = { false },
    private val sleepsAfter: (MediaItemId) -> Boolean = { false },
    private val explore: suspend (MediaItemId) -> Boolean = { false },
    private val otherKindLeft: () -> Pair<Listening, Int>? = { null },
    /** Items that would not play in any way, which is no end: nothing of them was played. */
    private val nothingLeftOf: Flow<MediaItemId> = emptyFlow(),
    private val isStillPlaying: (MediaItemId) -> Boolean = { true },
) {
    @Volatile var choosesNext: Boolean = false
        private set

    /** Whether something played since the queue last went round, or it would go round items that all fail. */
    private var somethingPlayed = false

    private val _staysAfter = MutableStateFlow<PlaybackEvent.Ended?>(null)

    /** The end at which the queue stays because auto-play next is off, until another item ends or it goes on. */
    val staysAfter: StateFlow<PlaybackEvent.Ended?> = _staysAfter.asStateFlow()

    /** What would have followed at that end, had auto-play next been on. It must be on by now. */
    fun goOnAfterAll() {
        val ended = _staysAfter.getAndUpdate { null } ?: return
        if (!isStillPlaying(ended.itemId)) {
            Diag.log("advance", "dewidebug not going on after ${ended.itemId.value}: something else was chosen since")
            return
        }
        scope.launch { choosing { advancePast(ended) } }
    }

    fun start() {
        // Said out loud so "nothing ended" and "the advancer was not running" stop looking
        // identical in a report. Dewi asked whether a report showed auto-play-next failing;
        // it showed no end-of-video at all, and without this line there is no way to tell
        // that apart from a collector that never started or was cancelled.
        Diag.log("advance", "watching for end of playback (auto-play next is ${onOrOff()})")
        scope.launch { nothingLeftOf.collect(::goPast) }
        scope.launch {
            events.collect { event ->
                if (event is PlaybackEvent.Ended || event is PlaybackEvent.CrossedOver) {
                    somethingPlayed = true
                    _staysAfter.value = null
                }
                when (event) {
                    is PlaybackEvent.Ended -> if (sleepsAfter(event.itemId)) {
                        Diag.log("advance", "not advancing past ${event.itemId.value}: the sleep timer stops after it")
                    } else {
                        choosing { advancePast(event) }
                    }
                    is PlaybackEvent.CarriedOn -> Unit
                    // The queue goes on with what is left of the item. If that is nothing, [nothingLeftOf] says so.
                    is PlaybackEvent.CouldNotPlay, is PlaybackEvent.PictureLeftOut -> Unit
                    is PlaybackEvent.RefusedThere -> Unit
                    is PlaybackEvent.CrossedOver -> Diag.log(
                        "advance",
                        "${event.fromItemId.value} did not end here: the player crossed to ${event.itemId.value}",
                    )
                }
            }
        }
    }

    private suspend fun <T> choosing(next: suspend () -> T): T {
        choosesNext = true
        return try {
            next()
        } finally {
            choosesNext = false
        }
    }

    /**
     * Past an item that would not play. Repeat one and Explore do not count here: the one would try it for ever, and
     * the other follows on something that was watched.
     */
    private suspend fun goPast(failed: MediaItemId) {
        val staysBecause = when {
            !isStillPlaying(failed) -> "something else was chosen since"
            !isEnabled() -> "auto-play next is off"
            sleepsAfter(failed) -> "the sleep timer stops after it"
            else -> null
        }
        val moved = staysBecause == null && choosing {
            goesRound(repeat().repeatsGroup) { restartGroup(failed) } ||
                advance() ||
                goesRound(repeat().repeatsQueue, fromTheTop)
        }
        Diag.log(
            "advance",
            "dewidebug ${failed.value} would not play -> " +
                if (moved) "the queue goes on" else "it stops here: ${staysBecause ?: "nothing else in it would play"}",
        )
    }

    private suspend fun goesRound(repeats: Boolean, start: suspend () -> Boolean): Boolean {
        val started = repeats && somethingPlayed && start()
        if (started) somethingPlayed = false
        return started
    }

    private fun onOrOff(): String = if (isEnabled()) "on" else "off"

    private suspend fun advancePast(ended: PlaybackEvent.Ended) {
        val id = ended.itemId.value
        val mode = repeat()
        if (mode == RepeatMode.ONE) {
            Diag.log("advance", "$id ended at ${ended.atMs}ms; repeat one is on -> replayed=${replay()}")
            return
        }
        if (!isEnabled()) {
            // The one refusal left, and it still says so: an item ending with nothing happening
            // is otherwise indistinguishable from the advancer being dead.
            Diag.log("advance", "not advancing past $id: auto-play next is off")
            _staysAfter.value = ended
            return
        }
        if (mode.repeatsGroup && restartGroup(ended.itemId)) {
            Diag.log("advance", "$id ended at ${ended.atMs}ms; repeat group is on -> its group started again")
            return
        }
        val playedUntilNow = isStillPlaying(ended.itemId)
        val explored = explore(ended.itemId)
        if (!explored && playedUntilNow && !isStillPlaying(ended.itemId)) {
            Diag.log("advance", "dewidebug the queue does not go on after $id: something else was chosen meanwhile")
            return
        }
        val advanced = explored || advance()
        Diag.log(
            "advance",
            "$id ended at ${ended.atMs}ms -> " +
                if (explored) "Explore is on: a related video follows, the queue waits" else "queue advance=$advanced",
        )
        if (!advanced) afterTheQueue(id, mode)
    }

    private suspend fun afterTheQueue(id: String, mode: RepeatMode) {
        val other = otherKindLeft()
        when {
            mode.repeatsQueue && fromTheTop() ->
                Diag.log("advance", "queue ran out and repeat queue is on -> started again from the top, in kind")
            other != null -> Diag.log(
                "advance",
                "stopping after $id: only ${other.second} ${other.first.word} item(s) are left in the queue, so " +
                    "auto-play stays out of ${other.first.word}; the music/talk button carries on with them",
            )
            else -> {
                if (mode.repeatsQueue) {
                    Diag.log(
                        "advance",
                        "repeat queue is on but nothing from the top would play"
                    )
                }
                Diag.log("advance", "queue had nothing playable; trying a related video")
                whenQueueEmpty()
            }
        }
    }
}

internal fun followsByItself(autoPlay: Boolean, repeat: RepeatMode): Boolean = autoPlay || repeat == RepeatMode.ONE
