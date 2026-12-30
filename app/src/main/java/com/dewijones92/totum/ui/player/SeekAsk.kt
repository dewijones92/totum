package com.dewijones92.totum.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ui.common.LocalLivePosition
import kotlin.math.abs

internal enum class SeekSource(val words: String) {
    SEEK_BAR("the seek bar"),
    CHAPTER_LIST("the chapter list"),
    DIGEST_CHAPTER("a chapter of the transcript digest"),
    ASK_MOMENT("a moment in an Ask answer"),
    TIME_LINK("a time link in the description"),
    COMMENT_TIME_LINK("a time link in a comment"),
    TRANSCRIPT_LINE("a transcript line"),
    SONG_LINE("a line of the song"),
    OTHER_PLACE("the other place on the item's page"),
}

internal data class SeekAsk(val source: SeekSource, val toMs: Long, val detail: String = "")

internal fun seekAskLine(ask: SeekAsk, fromMs: Long?): String {
    val from = fromMs?.let { "${it}ms" } ?: "a place the screen could not read"
    val jump = fromMs?.let { " (${if (ask.toMs >= it) "+" else ""}${ask.toMs - it}ms)" }.orEmpty()
    val how = ask.detail.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
    return "dewidebug ${ask.source.words} asked for a seek from $from to ${ask.toMs}ms$jump$how"
}

internal fun askSeek(ask: SeekAsk, fromMs: Long?, seekTo: (Long) -> Unit) {
    Diag.log(SEEK_TAG, seekAskLine(ask, fromMs))
    seekTo(ask.toMs)
}

@Composable
internal fun rememberSeekAsks(seekTo: (Long) -> Unit): (SeekAsk) -> Unit {
    val live = LocalLivePosition.current
    val target = rememberUpdatedState(seekTo)
    return remember(live) { { ask: SeekAsk -> askSeek(ask, live?.value?.positionMs, target.value) } }
}

internal enum class SeekGesture(val words: String) {
    TAP("a tap"),
    DRAG("a drag"),
}

internal data class SeekBarTouch(
    val fromMs: Long,
    val firstMs: Long,
    val toMs: Long,
    val changes: Int,
    val heldMs: Long,
    val lengthMs: Long,
)

internal data class SeekBarPlace(
    val onVideo: Boolean,
    val controlsShown: Boolean,
    val fullScreen: Boolean,
    val landscape: Boolean,
)

internal class SeekBarOnVideo(val fullScreen: Boolean, val controlsShown: () -> Boolean)

internal fun seekGesture(touch: SeekBarTouch): SeekGesture {
    val travel = abs(touch.toMs - touch.firstMs)
    val still = travel <= touch.lengthMs / TAP_TRAVEL_DIVISOR
    return if (touch.changes <= TAP_MAX_CHANGES && still) SeekGesture.TAP else SeekGesture.DRAG
}

internal fun seekBarDetail(touch: SeekBarTouch, place: SeekBarPlace): String {
    val where = if (place.onVideo) "over the video" else "under the artwork"
    return "${seekGesture(touch).words} on the seek bar $where; the first touch landed at ${touch.firstMs}ms " +
        "(${touch.firstMs - touch.fromMs}ms from the thumb at ${touch.fromMs}ms), then moved " +
        "${touch.toMs - touch.firstMs}ms in ${touch.changes} change(s) over ${touch.heldMs}ms " +
        "[length=${touch.lengthMs}ms controlsShown=${place.controlsShown} fullScreen=${place.fullScreen} " +
        "landscape=${place.landscape}]"
}

private const val SEEK_TAG = "seek"
private const val TAP_MAX_CHANGES = 3
private const val TAP_TRAVEL_DIVISOR = 100
