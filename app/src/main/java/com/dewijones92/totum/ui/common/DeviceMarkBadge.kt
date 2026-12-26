package com.dewijones92.totum.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.targets.DeviceMark
import com.dewijones92.totum.targets.DeviceMarkState
import com.dewijones92.totum.targets.NotedPlace
import com.dewijones92.totum.ui.queue.asColour
import kotlin.time.Duration.Companion.milliseconds

internal val LocalDeviceMarks =
    staticCompositionLocalOf<State<Map<String, DeviceMark>>> { mutableStateOf(emptyMap()) }

@Composable
internal fun deviceMarkOf(id: MediaItemId): DeviceMark? {
    val marks = LocalDeviceMarks.current
    return remember(marks, id) { derivedStateOf { marks.value[id.value] } }.value
}

@Composable
internal fun DeviceMarkBadge(id: MediaItemId, modifier: Modifier = Modifier) {
    val mark = deviceMarkOf(id)
    val reached = reachedInRow(id).takeIf { mark == null || mark.state == DeviceMarkState.PLAYED }
    val words = reached?.reachedWords() ?: mark?.words() ?: return
    val colour = mark?.takeIf { reached == null || it.label == reached.from }?.colour?.asColour()
        ?: MaterialTheme.colorScheme.outline
    Surface(
        shape = MaterialTheme.shapes.small,
        color = colour.copy(alpha = MARK_FILL),
        border = BorderStroke(1.dp, colour),
        modifier = modifier.testTag(DEVICE_MARK_TAG),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = words,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }
}

/** The history keeps the label it was written with, so the word for this device is made now, from the id. */
private val DeviceMark.name: String
    get() = if (deviceId == TargetColours.PHONE_ID) DeviceWord.thisDevice else label.substringAfter(' ', label)

fun DeviceMark.words(): String = deviceStateWords(
    state,
    name,
    positionMs,
    playedGlyph = label.substringBefore(' '),
)

fun deviceStateWords(
    state: DeviceMarkState,
    name: String,
    positionMs: Long = 0,
    playedGlyph: String = "📺",
): String = when (state) {
    DeviceMarkState.STARTING -> "⏳ Starting on $name"
    DeviceMarkState.PLAYING -> "▶️ Playing on $name"
    DeviceMarkState.PAUSED -> "⏸️ Paused${pausedPlace(positionMs)} on $name"
    DeviceMarkState.PLAYED -> "$playedGlyph Played on $name"
}

fun NotedPlace.reachedWords(): String? = from?.let { device ->
    val at = formatClock((positionMs ?: 0).milliseconds)
    "${device.substringBefore(' ')} Reached $at on ${device.substringAfter(' ', device)}"
}

fun remoteHeadingWords(state: TargetState, idle: String): String = when {
    state.current == null -> idle
    state.starting -> deviceStateWords(DeviceMarkState.STARTING, state.target.label)
    state.playing -> deviceStateWords(DeviceMarkState.PLAYING, state.target.label)
    else -> deviceStateWords(DeviceMarkState.PAUSED, state.target.label, state.positionMs)
}

private fun pausedPlace(positionMs: Long): String =
    if (positionMs > 0) " at ${formatClock(positionMs.milliseconds)}" else ""

const val DEVICE_MARK_TAG = "device-mark"
private const val MARK_FILL = 0.18f
