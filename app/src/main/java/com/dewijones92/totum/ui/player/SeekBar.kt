package com.dewijones92.totum.ui.player

import android.content.res.Configuration
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.Chapter
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.playback.BufferAhead
import com.dewijones92.totum.playback.BufferGauge
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.ui.common.live
import com.dewijones92.totum.ui.common.liveNow
import kotlinx.coroutines.delay

/**
 * The scrubber: a slider over the current position, the elapsed/total times,
 * and (for anything with skip segments) a SponsorBlock-style strip under it.
 * Used both below the artwork (audio) and overlaid on the video.
 */
@Composable
internal fun SeekBar(
    state: PlaybackState,
    onSeekTo: (SeekAsk) -> Unit,
    modifier: Modifier = Modifier,
    bufferAhead: BufferAhead? = rememberBufferAhead(state),
    onVideo: SeekBarOnVideo? = null,
) {
    val live = state.live()
    val duration = live.durationMs
    var dragValue by remember(state.itemId) { mutableStateOf<Float?>(null) }
    val position = dragValue?.toLong() ?: live.positionMs
    val touch = remember(state.itemId) { SeekBarTouchTracker() }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    Column(modifier = modifier.fillMaxWidth()) {
        if (liveNow(state.itemId, state.contentKind)) {
            Text(
                text = stringResource(R.string.tag_live),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (duration != null) {
            DisposableEffect(Unit) { onDispose { dragValue = null } }
            Slider(
                value = position.coerceIn(0, duration).toFloat(),
                onValueChange = {
                    touch.changed(it.toLong(), live.positionMs)
                    dragValue = it
                },
                onValueChangeFinished = {
                    dragValue?.let { value ->
                        val place = SeekBarPlace(
                            onVideo = onVideo != null,
                            controlsShown = onVideo?.controlsShown?.invoke() ?: true,
                            fullScreen = onVideo?.fullScreen ?: false,
                            landscape = landscape,
                        )
                        val detail = seekBarDetail(touch.finished(value.toLong(), duration), place)
                        onSeekTo(SeekAsk(SeekSource.SEEK_BAR, value.toLong(), detail))
                    }
                    touch.reset()
                    dragValue = null
                },
                valueRange = 0f..duration.toFloat(),
            )
            BufferStrip(state.itemId.value, live.positionMs, live.bufferedPositionMs, duration)
            SkipSegmentBar(state.skipSegments, duration)
            ChapterMarkerBar(state.chapters, duration)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(formatTime(position), style = MaterialTheme.typography.labelMedium)
                BufferAheadLabel(bufferAhead, Modifier.weight(1f).padding(horizontal = 8.dp))
                Text(formatTime(duration), style = MaterialTheme.typography.labelMedium)
            }
        } else {
            Text(
                text = formatTime(live.positionMs),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

private class SeekBarTouchTracker {
    private var fromMs = 0L
    private var firstMs = 0L
    private var changes = 0
    private var startedAt = 0L

    fun changed(valueMs: Long, positionMs: Long) {
        if (changes == 0) {
            fromMs = positionMs
            firstMs = valueMs
            startedAt = SystemClock.uptimeMillis()
        }
        changes++
    }

    fun finished(toMs: Long, lengthMs: Long): SeekBarTouch =
        SeekBarTouch(fromMs, firstMs, toMs, changes, SystemClock.uptimeMillis() - startedAt, lengthMs)

    fun reset() {
        changes = 0
    }
}

@Composable
private fun BufferStrip(itemId: String, positionMs: Long, bufferedMs: Long, durationMs: Long) {
    if (durationMs <= 0) return
    val played = remember(itemId) { PlayedSpans() }
    played.at(positionMs)
    val behind = MaterialTheme.colorScheme.secondary.copy(alpha = STRIP_ALPHA)
    val ahead = MaterialTheme.colorScheme.primary.copy(alpha = STRIP_ALPHA)
    val base = MaterialTheme.colorScheme.outlineVariant.copy(alpha = BASE_ALPHA)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SLIDER_THUMB_INSET)
            .height(SEGMENT_BAR_HEIGHT)
            .testTag(BUFFER_STRIP_TAG),
    ) {
        drawRect(color = base, size = size)
        played.spans.forEach { span ->
            val startX = fractionX(span.first, durationMs)
            val endX = fractionX(span.last, durationMs)
            drawRect(
                color = behind,
                topLeft = Offset(startX, 0f),
                size = Size((endX - startX).coerceAtLeast(1f), size.height)
            )
        }
        if (bufferedMs > positionMs) {
            val startX = fractionX(positionMs, durationMs)
            val endX = fractionX(bufferedMs, durationMs)
            drawRect(
                color = ahead,
                topLeft = Offset(startX, 0f),
                size = Size((endX - startX).coerceAtLeast(1f), size.height)
            )
        }
    }
}

/**
 * A thin SponsorBlock-style strip under the scrubber marking the skip segments
 * (green), so you can see what will be auto-skipped. Inset to line up with the
 * slider's track (which is padded by the thumb radius). Nothing drawn when
 * there are no segments.
 */
@Composable
private fun SkipSegmentBar(segments: List<SkipSegment>, durationMs: Long) {
    if (segments.isEmpty() || durationMs <= 0) return
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SLIDER_THUMB_INSET)
            .height(SEGMENT_BAR_HEIGHT),
    ) {
        segments.forEach { segment ->
            val startX = fractionX(segment.start.inWholeMilliseconds, durationMs)
            val endX = fractionX(segment.end.inWholeMilliseconds, durationMs)
            drawRect(
                color = SponsorSegmentColor,
                topLeft = Offset(startX, 0f),
                size = Size((endX - startX).coerceAtLeast(1f), size.height),
            )
        }
    }
}

/**
 * The sponsor segments spelled out as time ranges (e.g. "2:10 – 3:05"), in the
 * same green as the strip, so it's clear exactly what gets auto-skipped and when.
 */
@Composable
internal fun SponsorSegments(segments: List<SkipSegment>, modifier: Modifier = Modifier) {
    if (segments.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.sponsor_segments_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        segments.sortedBy { it.start }.forEach { segment ->
            val range = "${formatTime(segment.start.inWholeMilliseconds)} – " +
                formatTime(segment.end.inWholeMilliseconds)
            Text(
                text = range,
                style = MaterialTheme.typography.labelLarge,
                color = SponsorSegmentColor,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
    }
}

/**
 * Thin vertical ticks under the scrubber at each chapter's start, so chapter
 * boundaries are visible while scrubbing. Amber, to read on both the light
 * (audio) and dark (video) backgrounds and stay distinct from the sponsor green.
 */
@Composable
private fun ChapterMarkerBar(chapters: List<Chapter>, durationMs: Long) {
    if (chapters.isEmpty() || durationMs <= 0) return
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SLIDER_THUMB_INSET)
            .height(SEGMENT_BAR_HEIGHT),
    ) {
        val tickWidth = CHAPTER_TICK_WIDTH.toPx()
        chapters.forEach { chapter ->
            val x = fractionX(chapter.start.inWholeMilliseconds, durationMs)
            drawRect(
                color = ChapterMarkerColor,
                topLeft = Offset((x - tickWidth / 2).coerceAtLeast(0f), 0f),
                size = Size(tickWidth, size.height),
            )
        }
    }
}

/** The chapters as a tappable list; tapping one seeks the player to its start. */
@Composable
internal fun ChapterList(
    chapters: List<Chapter>,
    onSeekTo: (SeekAsk) -> Unit,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
) {
    if (chapters.isEmpty()) return
    val sorted = chapters.sortedBy { it.start }
    Column(modifier = modifier.fillMaxWidth()) {
        if (showTitle) {
            Text(
                text = stringResource(R.string.chapters_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        sorted.forEachIndexed { index, chapter ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val detail = "chapter ${index + 1} of ${sorted.size} tapped"
                        onSeekTo(SeekAsk(SeekSource.CHAPTER_LIST, chapter.start.inWholeMilliseconds, detail))
                    }
                    .padding(vertical = 6.dp),
            ) {
                Text(
                    text = formatTime(chapter.start.inWholeMilliseconds),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = chapter.title,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
    }
}

/** X position on a full-width strip for [ms] into a [durationMs] track, clamped to the ends. */
private fun DrawScope.fractionX(ms: Long, durationMs: Long): Float =
    (ms.toFloat() / durationMs).coerceIn(0f, 1f) * size.width

private val SLIDER_THUMB_INSET = 10.dp
private val SEGMENT_BAR_HEIGHT = 4.dp
private const val STRIP_ALPHA = 0.45f
private const val BASE_ALPHA = 0.5f
internal const val BUFFER_STRIP_TAG = "buffer-strip"
private val CHAPTER_TICK_WIDTH = 2.dp
private val SponsorSegmentColor = Color(0xFF2ECC71) // SponsorBlock's brand green
private val ChapterMarkerColor = Color(0xFFFFC107) // amber — visible on light and dark

/**
 * How many seconds of the file you actually hold ahead of the playhead.
 *
 * Dewi, 2026-08-02: *"lets make it clear in the gui how much of the 'future' of the file is
 * downloaded"*. Shown only once it has been LOW for a moment, because a healthy buffer is not
 * news — a permanent "312s buffered" would be noise on every well-behaved video and would stop
 * being read long before the one time it mattered.
 *
 * The direction is the point once it is low. A small buffer that is filling will be fine; one
 * that is draining will not. A LARGE buffer draining is the player's ordinary cycle between
 * loads, and showing it made the label blink under the scrubber every second (2026-09-26).
 */
@Composable
private fun BufferAheadLabel(ahead: BufferAhead?, modifier: Modifier) {
    Text(
        text = when {
            ahead == null -> ""
            ahead.falling -> stringResource(R.string.buffer_ahead_falling, ahead.seconds)
            else -> stringResource(R.string.buffer_ahead, ahead.seconds)
        },
        style = MaterialTheme.typography.labelSmall,
        textAlign = TextAlign.Center,
        color = if (ahead?.falling == true) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = modifier,
    )
}

@Composable
internal fun BufferAheadProbe(steady: PlaybackState, onChange: (BufferAhead?) -> Unit) {
    val ahead = rememberBufferAhead(steady)
    SideEffect { onChange(ahead) }
}

@Composable
internal fun rememberBufferAhead(steady: PlaybackState): BufferAhead? {
    val state = steady.live()
    val gauge = remember { BufferGauge() }
    var wokenAt by remember { mutableLongStateOf(0L) }
    val now = maxOf(SystemClock.elapsedRealtime(), wokenAt)
    val ahead = gauge.update(state, now)
    val waitMs = gauge.waitMs(now)
    LaunchedEffect(waitMs == null, state.itemId) {
        if (waitMs != null) {
            delay(waitMs)
            wokenAt = SystemClock.elapsedRealtime()
        }
    }
    val destination = LocalPlayerDestination.current
    LaunchedEffect(destination?.id, state.itemId) {
        if (destination != null) {
            Diag.log(
                "buffer",
                "dewidebug ${destination.id}: no phone buffer line on the player for ${state.itemId.value}; " +
                    "a device has no phone buffer and its state carries no buffer figure",
            )
        }
    }
    return ahead.takeIf { destination == null }
}
