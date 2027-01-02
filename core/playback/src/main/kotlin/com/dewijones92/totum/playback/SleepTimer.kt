package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.Chapter
import com.dewijones92.totum.domain.ChapterBoundaries
import com.dewijones92.totum.domain.ChapterEnd
import com.dewijones92.totum.domain.ChapterStopVerdict
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.describe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Pauses playback after a chosen delay — the classic "stop after N minutes"
 * sleep timer. Counts down once a second so the UI can show the time left, and
 * only pauses if something is still playing, or trying to, when it fires. Works for both
 * pillars since it drives the one [PlaybackController].
 *
 * Also stops **at the end of the current item** ([stopAfterCurrentItem]), which is what
 * you actually want falling asleep to a podcast: a fixed 30 minutes either cuts the
 * episode off mid-sentence or runs on into the next one.
 */
@Suppress("TooManyFunctions")
public class SleepTimer(
    private val controller: PlaybackController,
    private val scope: CoroutineScope,
    private val movesOnByItself: () -> Boolean = { false },
    private val fade: () -> Duration = { Duration.ZERO },
) {
    private val _state = MutableStateFlow<SleepTimerState>(SleepTimerState.Off)
    public val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private val _cancellations = MutableSharedFlow<SleepTimerCancelled>(extraBufferCapacity = 1)
    public val cancellations: SharedFlow<SleepTimerCancelled> = _cancellations

    private val _finished = MutableSharedFlow<SleepTimerFinished>(extraBufferCapacity = 1)
    public val finished: SharedFlow<SleepTimerFinished> = _finished

    private var armedBy: Any? = null
    private var castBase: Float? = null
    private var noFadeLogged = false

    private var job: Job? = null
    private var ramp = FadeRamp(Duration.ZERO)

    /** Starts (or restarts) the timer for [duration]. */
    public fun start(duration: Duration) {
        release()
        ramp = FadeRamp(minOf(fade(), duration))
        job = scope.launch {
            var remaining = duration
            var endedFor = Duration.ZERO
            var reasonsWhilePlaying = controller.state.value?.reasonsGiven ?: 0
            _state.value = SleepTimerState.Running(remaining)
            while (isActive && remaining > Duration.ZERO) {
                val step = if (ramp.length > Duration.ZERO && remaining <= ramp.length) FADE_TICK else TICK
                delay(step)
                remaining -= step
                val now = controller.state.value
                if (now?.hasEnded == true) {
                    endedFor += step
                } else {
                    endedFor = Duration.ZERO
                    reasonsWhilePlaying = now?.reasonsGiven ?: 0
                }
                _state.value = SleepTimerState.Running(remaining.coerceAtLeast(Duration.ZERO))
                fadeTo(remaining)
            }
            val atZero = controller.state.value
            val stopped = if (atZero?.hasEnded == true && endedFor < BETWEEN_ITEMS && movesOnByItself()) {
                stopWhatFollows(atZero, BETWEEN_ITEMS - endedFor, reasonsWhilePlaying)
            } else {
                stopPlayback(atZero, "the countdown ended")
                true
            }
            restoreVolume("the countdown ended")
            _state.value = SleepTimerState.Off
            if (stopped) _finished.tryEmit(SleepTimerFinished("the countdown ended"))
        }
    }

    private suspend fun stopWhatFollows(ended: PlaybackState, within: Duration, reasonsWhilePlaying: Int): Boolean {
        Diag.log(
            "sleep",
            "dewidebug the countdown ended between two items: ${ended.itemId.value} has ended and something may " +
                "follow by itself, so the timer waits up to $within for it [reason=${ended.playReason?.describe()} " +
                "reasonsGiven=${ended.reasonsGiven} whilePlaying=$reasonsWhilePlaying]",
        )
        val settled = withTimeoutOrNull(within) {
            controller.state.first { it == null || it.itemId != ended.itemId || it.isPlaying }
        }
        return when {
            settled == null -> {
                stopPlayback(controller.state.value, "nothing followed ${ended.itemId.value}")
                true
            }
            settled.isAnotherPlayThan(ended, reasonsWhilePlaying) && settled.startedByItself() -> {
                stopPlayback(settled, "the countdown ended just before this item started by itself")
                true
            }
            else -> {
                Diag.log(
                    "sleep",
                    "dewidebug sleep timer done, leaving ${settled.itemId.value} alone: a person started it after " +
                        "${ended.itemId.value} ended [reason=${settled.playReason?.describe()} " +
                        "reasonsGiven=${settled.reasonsGiven} whilePlaying=$reasonsWhilePlaying]",
                )
                false
            }
        }
    }

    private fun PlaybackState.isAnotherPlayThan(ended: PlaybackState, reasonsWhilePlaying: Int): Boolean =
        itemId != ended.itemId || reasonsGiven > reasonsWhilePlaying

    private fun PlaybackState.startedByItself(): Boolean = when (val why = playReason) {
        is PlayReason.Next,
        is PlayReason.RepeatGroup,
        PlayReason.RepeatQueue,
        PlayReason.RepeatOne,
        is PlayReason.Explore,
        is PlayReason.RelatedAfterQueue,
        PlayReason.NewUpload,
        -> true
        is PlayReason.Radio -> why.carriedOn
        is PlayReason.Chosen, is PlayReason.Previous, null -> false
    }

    /**
     * Stops when the current item finishes, however long that is.
     *
     * Ends on the first change away from this item, which covers the user skipping on: having
     * asked to stop after this one, being carried into another would be the wrong answer either way.
     */
    public fun stopAfterCurrentItem(owner: Any? = null) {
        val current = controller.state.value?.itemId ?: return
        stopAfterLastOf(listOf(current), owner) { SleepTimerState.AfterCurrentItem }
    }

    /**
     * Stops where the chapter playing now ends, through the same fade as every other timer.
     *
     * Returns false, arming nothing, when the item has no chapters. The last chapter ends with the
     * item, so it rides the queue's own "does the timer stop here" question rather than watching the
     * position, which would run past an item that ends before the next tick.
     */
    public fun stopAtEndOfChapter(owner: Any? = null): Boolean {
        val state = controller.state.value
        val end = state?.let { ChapterBoundaries.endOfChapterAt(it.chapters, it.positionMs, it.durationMs) }
        if (state == null || end == null) {
            Diag.log(
                "sleep",
                "dewidebug end-of-chapter sleep refused: ${state?.itemId?.value ?: "nothing playing"} has " +
                    "${state?.chapters?.size ?: 0} chapter(s), so there is no boundary to stop at",
            )
            return false
        }
        Diag.log(
            "sleep",
            "dewidebug sleep timer set to stop at the end of chapter \"${end.title}\" of ${state.itemId.value} " +
                "[chapters=${state.chapters.size} positionMs=${state.positionMs} " +
                "boundaryMs=${end.boundaryMs ?: "the end of the item"} last=${end.last}]",
        )
        if (end.last) {
            stopAfterLastOf(listOf(state.itemId), owner) { SleepTimerState.AtEndOfChapter(end.title) }
        } else {
            armChapter(state.itemId, state.chapters, end, owner)
        }
        return true
    }

    private fun armChapter(itemId: MediaItemId, chapters: List<Chapter>, first: ChapterEnd, owner: Any?) {
        release()
        armedBy = owner
        ramp = FadeRamp(fade())
        var armed = first
        job = scope.launch {
            controller.state.collect { state ->
                if (state == null || state.itemId != itemId) {
                    stopPlayback(state, "playback moved off ${itemId.value}, whose chapter it waited on")
                    armedBy = null
                    restoreVolume("playback moved off the item the chapter timer was waiting on")
                    _state.value = SleepTimerState.Off
                    job?.cancel()
                    return@collect
                }
                val known = state.chapters.ifEmpty { chapters }
                val slack = (state.speed * SLACK_PER_SPEED_MS).toLong().coerceAtLeast(MIN_SLACK_MS)
                when (val verdict = ChapterBoundaries.judge(armed, known, state.positionMs, state.durationMs, slack)) {
                    is ChapterStopVerdict.Wait -> {
                        _state.value = SleepTimerState.AtEndOfChapter(armed.title)
                        armed.boundaryMs?.let { boundary ->
                            val speed = state.speed.takeIf { it > 0f } ?: 1f
                            fadeTo(((boundary - state.positionMs) / speed).toLong().milliseconds)
                        }
                    }
                    ChapterStopVerdict.Fire -> {
                        Diag.log(
                            "sleep",
                            "dewidebug sleep timer fires: chapter \"${armed.title}\" of ${itemId.value} ended " +
                                "[boundaryMs=${armed.boundaryMs} positionMs=${state.positionMs}]",
                        )
                        stopPlayback(state, "the chapter ended")
                        armedBy = null
                        restoreVolume("the chapter ended")
                        _state.value = SleepTimerState.Off
                        _finished.tryEmit(SleepTimerFinished("the chapter ended"))
                        job?.cancel()
                    }
                    is ChapterStopVerdict.Retarget -> retarget(itemId, verdict.end, state, owner) { armed = it }
                }
            }
        }
    }

    private fun retarget(
        itemId: MediaItemId,
        end: ChapterEnd,
        state: PlaybackState,
        owner: Any?,
        keep: (ChapterEnd) -> Unit,
    ) {
        Diag.log(
            "sleep",
            "dewidebug chapter sleep timer moved to chapter \"${end.title}\" of ${itemId.value}: playback is at " +
                "${state.positionMs}ms, outside the chapter it was set for " +
                "[boundaryMs=${end.boundaryMs ?: "item end"}]",
        )
        if (end.last) {
            stopAfterLastOf(listOf(itemId), owner) { SleepTimerState.AtEndOfChapter(end.title) }
            return
        }
        restoreVolume("a seek moved the chapter boundary")
        ramp = FadeRamp(fade())
        keep(end)
        _state.value = SleepTimerState.AtEndOfChapter(end.title)
    }

    /** Stops when the last of [itemIds], the rest of an album or playlist in play order, finishes. */
    public fun stopAtEndOf(itemIds: List<MediaItemId>, title: String) {
        if (itemIds.isEmpty()) return
        stopAfterLastOf(
            itemIds,
            null
        ) { playing -> SleepTimerState.AtEndOf(title, itemIds.size - itemIds.indexOf(playing)) }
    }

    /** The item playback stops after, while a timer of that kind is armed. */
    public val stopsAfterItem: MediaItemId? get() = stopsAfter

    /**
     * Asked by the queue as [itemId] ends: true when the timer stops here, and it fires.
     *
     * The queue asks rather than the timer watching for the end, because the end arrives with
     * nothing playing: a timer that disarmed on it paused nothing and the queue went on to the next
     * item anyway.
     */
    public fun firesAfter(itemId: MediaItemId): Boolean {
        if (stopsAfter != itemId) return false
        Diag.log("sleep", "dewidebug sleep timer fires: $itemId ended and the timer was set to stop after it")
        disarm()
        _finished.tryEmit(SleepTimerFinished("item ${itemId.value} ended"))
        return true
    }

    private var stopsAfter: MediaItemId? = null

    private fun stopAfterLastOf(
        itemIds: List<MediaItemId>,
        owner: Any?,
        describe: (MediaItemId) -> SleepTimerState,
    ) {
        release()
        stopsAfter = itemIds.last()
        armedBy = owner
        ramp = FadeRamp(fade())
        job = scope.launch {
            controller.state.collect { state ->
                if (state == null || state.itemId !in itemIds) {
                    stopPlayback(state, "playback moved off the items it waited on")
                    stopsAfter = null
                    armedBy = null
                    restoreVolume("playback moved off the items the timer was waiting on")
                    _state.value = SleepTimerState.Off
                    job?.cancel()
                } else {
                    _state.value = describe(state.itemId)
                    if (state.itemId == itemIds.last()) fadeToEndOf(state)
                }
            }
        }
    }

    private fun stopPlayback(state: PlaybackState?, why: String) {
        val live = state?.takeIf { !it.hasEnded }
        Diag.log(
            "sleep",
            "dewidebug sleep timer done, $why: " +
                (if (live?.wantsToPlay == true) "pausing ${live.itemId.value}" else "nothing was playing to pause") +
                " [item=${state?.itemId?.value} playing=${state?.isPlaying} buffering=${state?.isBuffering} " +
                "wantsToPlay=${state?.wantsToPlay} ended=${state?.hasEnded} positionMs=${state?.positionMs}]",
        )
        if (live != null) controller.setPlaying(false)
    }

    private fun fadeToEndOf(state: PlaybackState) {
        val duration = state.durationMs?.takeIf { it > 0 && !state.live }
        if (duration == null) {
            noteNoFade("no fade: ${state.itemId} is live or has no known length")
            return
        }
        val speed = state.speed.takeIf { it > 0f } ?: 1f
        fadeTo(((duration - state.positionMs) / speed).toLong().milliseconds)
    }

    private fun noteNoFade(why: String) {
        if (noFadeLogged) return
        noFadeLogged = true
        Diag.log("sleep", "dewidebug sleep timer $why; playback still stops")
    }

    private fun fadeTo(remaining: Duration) {
        if (!ramp.faded && ramp.due(remaining) && !chooseOutput()) return
        val on = castBase?.let { "the TV volume (from ${percent(it)}%)" } ?: "the player"
        val gain = ramp.next(remaining, on) ?: return
        castBase?.let { controller.setCastVolume(it * gain) } ?: controller.setFadeLevel(gain)
    }

    private fun chooseOutput(): Boolean {
        val state = controller.state.value
        if (state?.onCastDevice != true) return true
        val volume = state.castVolume
        if (volume == null) {
            noteNoFade("no fade: casting to ${state.castDeviceName ?: "a device"}, which offers no volume to ramp")
            return false
        }
        castBase = volume.fraction
        return true
    }

    private fun percent(fraction: Float): Int = (fraction * PERCENT).roundToInt()

    private fun restoreVolume(why: String) {
        if (!ramp.end(why)) return
        val base = castBase
        castBase = null
        base?.let { controller.setCastVolume(it) } ?: controller.setFadeLevel(FULL)
    }

    private fun release() {
        job?.cancel()
        job = null
        stopsAfter = null
        armedBy = null
        noFadeLogged = false
        restoreVolume("the timer was released")
    }

    private fun disarm() {
        release()
        _state.value = SleepTimerState.Off
    }

    /** Cancels a running timer, leaving playback alone. */
    public fun cancel() {
        val wasArmed = _state.value != SleepTimerState.Off
        val owner = armedBy
        disarm()
        if (wasArmed) {
            Diag.log("sleep", "dewidebug sleep timer cancelled by the person (armed by ${owner ?: "the person"})")
            _cancellations.tryEmit(SleepTimerCancelled(owner))
        }
    }

    private companion object {
        val TICK: Duration = 1.seconds
        val FADE_TICK: Duration = 250.milliseconds
        val BETWEEN_ITEMS: Duration = 60.seconds
        const val FULL = 1f
        const val PERCENT = 100
        const val MIN_SLACK_MS = 2_000L
        const val SLACK_PER_SPEED_MS = 1_500f
    }
}

public data class SleepTimerCancelled(val owner: Any?)

public data class SleepTimerFinished(val reason: String)

/** Whether a sleep timer is running, and how long is left. */
public sealed interface SleepTimerState {
    public data object Off : SleepTimerState
    public data class Running(val remaining: Duration) : SleepTimerState

    /** Armed with no countdown to show — it ends when the item does. */
    public data object AfterCurrentItem : SleepTimerState

    /** Ends with the last song of [title]; [songsLeft] counts the one playing. */
    public data class AtEndOf(val title: String, val songsLeft: Int) : SleepTimerState

    /** Ends where the chapter called [title] ends; empty for the lead-in before the first chapter. */
    public data class AtEndOfChapter(val title: String) : SleepTimerState
}
