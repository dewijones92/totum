package com.dewijones92.totum.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.transcript.Cue
import com.dewijones92.totum.data.transcript.indexAt

internal const val TRANSCRIPT_LINE_TAG = "transcriptLine"

/**
 * Lines with a time, a transcript's or a song's: the one that plays stays in view until a person scrolls, and a tap
 * on a line gives its number to [onTap].
 */
@Composable
internal fun LinesThatFollow(
    cues: List<Cue>,
    positionMs: Long,
    follow: Boolean = true,
    found: List<Int> = emptyList(),
    focused: Int? = null,
    onTap: (Int) -> Unit,
) {
    var following by remember { mutableStateOf(true) }
    val list = rememberLazyListState()
    val current = cues.indexAt(positionMs)
    KeepInView(list, current = current.takeIf { following && follow }, matched = focused)
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start && following) {
                following = false
                Diag.log("transcript", "scrolled by hand: no longer following the playing line")
            }
        }
    }
    if (!following) {
        AssistChip(onClick = { following = true }, label = { Text(stringResource(R.string.transcript_follow)) })
    }
    LazyColumn(state = list, modifier = Modifier.fillMaxWidth().height(LINES_HEIGHT.dp)) {
        itemsIndexed(cues, key = { i, cue -> "$i:${cue.startMs}" }) { i, cue ->
            TimedLine(cue, playing = i == current, found = i in found, focused = focused == i) {
                following = true
                onTap(i)
            }
        }
    }
}

@Composable
private fun KeepInView(list: LazyListState, current: Int?, matched: Int?) {
    LaunchedEffect(current) {
        current?.takeIf { it >= 0 }?.let { list.animateScrollToItem((it - LINES_ABOVE).coerceAtLeast(0)) }
    }
    LaunchedEffect(matched) {
        matched?.let { list.animateScrollToItem((it - LINES_ABOVE).coerceAtLeast(0)) }
    }
}

@Composable
private fun TimedLine(cue: Cue, playing: Boolean, found: Boolean, focused: Boolean, onTap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val background = when {
        focused -> colors.tertiaryContainer
        playing -> colors.primaryContainer
        found -> colors.secondaryContainer
        else -> colors.surface
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .clickable(onClick = onTap)
            .semantics { selected = playing }
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(TRANSCRIPT_LINE_TAG),
    ) {
        Text(formatTime(cue.startMs), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Text(
            cue.text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (playing) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

private const val LINES_ABOVE = 2
private const val LINES_HEIGHT = 420
