package com.dewijones92.totum.ui.common

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.delay

internal data class SurfaceReport(
    val itemId: String?,
    val held: IntSize,
    val shownAt: IntSize,
    val mayBeSet: Boolean,
    val hasVideoTrack: Boolean,
    val elsewhere: Boolean,
) {
    val missing: Boolean get() = hasVideoTrack && !elsewhere && (held.width <= 0 || held.height <= 0)

    fun line(openForMs: Long): String =
        "dewidebug the picture's place on the page after ${openForMs}ms for $itemId: " +
            (if (missing) "NO surface reached the player, so it is black" else "surface held") +
            " [app holds=${held.text()} shown at=${shownAt.text()} may be set=$mayBeSet videoTrack=$hasVideoTrack " +
            "elsewhere=$elsewhere; compare with \"picture surface for\", which is the service's side]"

    private fun IntSize.text() = "${width}x$height"
}

@Composable
internal fun ReportTheSurface(player: Player, shownAt: () -> IntSize) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(player, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            delay(SETTLED_MS)
            val report = reportOf(player, shownAt())
            val line = report.line(SETTLED_MS)
            if (report.missing) Diag.warn("video", line) else Diag.log("video", line)
        }
    }
}

@OptIn(UnstableApi::class)
private fun reportOf(player: Player, shownAt: IntSize) = SurfaceReport(
    itemId = player.currentMediaItem?.mediaId,
    held = player.surfaceSize.let { IntSize(it.width, it.height) },
    shownAt = shownAt,
    mayBeSet = player.isCommandAvailable(Player.COMMAND_SET_VIDEO_SURFACE),
    hasVideoTrack = player.currentTracks.containsType(C.TRACK_TYPE_VIDEO),
    elsewhere = player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE,
)

private const val SETTLED_MS = 5_000L
