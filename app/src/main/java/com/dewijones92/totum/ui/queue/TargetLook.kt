package com.dewijones92.totum.ui.queue

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material.icons.outlined.TabletAndroid
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.data.targets.TargetConnection
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.connection
import com.dewijones92.totum.data.targets.doingLine
import com.dewijones92.totum.data.targets.stateLine
import com.dewijones92.totum.data.targets.toQueueEntry
import com.dewijones92.totum.ui.common.face

internal fun TargetKind.icon(): ImageVector = when (this) {
    TargetKind.PHONE -> Icons.Outlined.PhoneAndroid
    TargetKind.SPEAKER -> Icons.Outlined.Speaker
    TargetKind.TV -> Icons.Outlined.Tv
    TargetKind.CHROMECAST -> Icons.Outlined.Cast
    TargetKind.BROWSER -> Icons.Outlined.Language
    TargetKind.OWN_DEVICE -> Icons.Outlined.TabletAndroid
}

@StringRes
internal fun TargetState.statusRes(): Int = when {
    starting -> R.string.target_status_starting
    playing -> R.string.target_status_playing
    else -> R.string.target_status_paused
}

/** A TV that is asleep is off. A device that somebody holds is not. */
@Composable
internal fun TargetState.connectionWords(): String =
    if (target.kind == TargetKind.OWN_DEVICE && connection == TargetConnection.ASLEEP) {
        stringResource(R.string.family_asleep_short)
    } else {
        connection.words()
    }

@Composable
internal fun TargetConnection.words(): String = stringResource(
    when (this) {
        TargetConnection.LINKED -> R.string.target_link_linked
        TargetConnection.READY -> R.string.target_link_ready
        TargetConnection.WAKING -> R.string.target_link_waking
        TargetConnection.ASLEEP -> R.string.target_link_asleep
        TargetConnection.RECONNECTING -> R.string.target_link_reconnecting
        TargetConnection.PROBLEM -> R.string.target_link_problem
    },
)

internal fun TargetConnection.dotColour(): Color = when (this) {
    TargetConnection.LINKED -> LINKED_GREEN
    TargetConnection.READY -> READY_GREY
    TargetConnection.WAKING, TargetConnection.RECONNECTING -> WORKING_AMBER
    TargetConnection.ASLEEP -> ASLEEP_GREY
    TargetConnection.PROBLEM -> PROBLEM_RED
}

@Composable
internal fun doingLines(states: List<TargetState>): Map<String, String> {
    val lines = LinkedHashMap<String, String>()
    for (state in states) {
        val title = state.current?.toQueueEntry()?.item?.item?.face()?.title
        lines[state.target.id] = state.doingLine(title)
    }
    return lines
}

internal fun stateLines(states: List<TargetState>): Map<String, String> =
    states.associate { it.target.id to it.stateLine() }

internal fun Color.readableOn(): Color = if (luminance() > BLACK_READS_BETTER_ABOVE) Color.Black else Color.White

private val LINKED_GREEN = Color(0xFF2E9E5B)
private val READY_GREY = Color(0xFF9AA0A6)
private val WORKING_AMBER = Color(0xFFE0A100)
private val ASLEEP_GREY = Color(0xFF5F6368)
private val PROBLEM_RED = Color(0xFFD93025)
private const val BLACK_READS_BETTER_ABOVE = 0.179f
