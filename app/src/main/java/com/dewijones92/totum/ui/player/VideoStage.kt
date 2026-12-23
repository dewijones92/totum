package com.dewijones92.totum.ui.player

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.BufferAhead
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.isLoading
import com.dewijones92.totum.ui.common.CountRecompositions
import com.dewijones92.totum.ui.common.LiveBadge
import com.dewijones92.totum.ui.common.VideoSurface
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The video with its controls overlaid, modern-player style: the transport
 * (skip / play-pause) sits centred over the picture and the seek bar along the
 * bottom, on a subtle scrim. Tapping the video toggles the controls, and they
 * auto-hide after a few seconds while playing. Everything else (title,
 * description, comments) scrolls below, in FullPlayer.
 */
/**
 * Fullscreen fills the screen; otherwise the video keeps its aspect ratio — except a
 * portrait video (a Short), which gets a bounded, centred stage, since filling the width
 * at 9:16 would make the inline player absurdly tall.
 */
private fun Modifier.stageSizing(aspect: Float?, fullscreen: Boolean, landscapeCap: Dp?): Modifier = when {
    fullscreen -> fillMaxSize()
    landscapeCap != null -> fillMaxWidth().height(landscapeCap)
    aspect != null && aspect < 1f -> fillMaxWidth().height(PORTRAIT_STAGE_HEIGHT)
    else -> fillMaxWidth().aspectRatio(aspect ?: DEFAULT_VIDEO_ASPECT_RATIO)
}

internal fun landscapeStageCap(widthDp: Float, viewportHeightDp: Float, aspect: Float?): Float? {
    if (widthDp <= viewportHeightDp) return null
    val natural = when {
        aspect != null && aspect < 1f -> PORTRAIT_STAGE_HEIGHT.value
        else -> widthDp / (aspect ?: DEFAULT_VIDEO_ASPECT_RATIO)
    }
    val cap = viewportHeightDp * LANDSCAPE_STAGE_SHARE
    return cap.takeIf { it < natural }
}

private const val LANDSCAPE_STAGE_SHARE = 0.5f

/**
 * What's drawn over the picture but under the controls: the buffering spinner, so a stall
 * reads as "loading" rather than a frozen frame, and the subtitle cues.
 */
@Composable
private fun BoxScope.OverPicture(state: PlaybackState, player: Player, controlsVisible: Boolean) {
    LoadingOverlay(state.isLoading(), Modifier.align(Alignment.Center))
    // Cues lift clear of the seek bar while the controls show, so the two never overlap.
    SubtitleCues(
        player = player,
        secondLine = rememberSecondCaptionLine(state),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = if (controlsVisible) CUES_BOTTOM_WITH_CONTROLS else CUES_BOTTOM),
    )
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VideoStageWithControls(
    state: PlaybackState,
    player: Player,
    settings: VideoSettings,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (SeekAsk) -> Unit,
    onSeekBackward: () -> Unit,
    onSeekForward: () -> Unit,
    onMore: (() -> Unit)? = null,
    gestureLocked: Boolean = false,
    onToggleGestureLock: () -> Unit = {},
) {
    CountRecompositions("stage")
    var controlsVisible by remember { mutableStateOf(true) }
    // Locked, the controls can neither be summoned nor left showing: the toggles go
    // quiet, the lock hides them as it lands, and the sheet below takes every touch.
    val toggleControls = { if (!gestureLocked) controlsVisible = !controlsVisible }
    val showControls = { if (!gestureLocked) controlsVisible = true }
    val swallowedWhileHiding = remember { SwallowedWhileHiding() }
    val bufferAhead = remember { mutableStateOf<BufferAhead?>(null) }
    BufferAheadProbe(state) { bufferAhead.value = it }
    // Auto-hide while playing; any toggle restarts the timer via the key change.
    LaunchedEffect(controlsVisible, state.isPlaying) {
        if (controlsVisible && state.isPlaying) {
            delay(CONTROLS_AUTOHIDE_MS)
            controlsVisible = false
        }
    }
    GestureLockEffects(fullscreen, gestureLocked) { controlsVisible = false }
    val aspect = state.videoAspectRatio
    val landscapeCap = rememberLandscapeStageCap(fullscreen, aspect)
    val sizing = Modifier.stageSizing(aspect, fullscreen, landscapeCap)
    // A 3-second hold on the fullscreen picture locks the screen (see GestureLock):
    // a toast says it happened, because the hold itself is invisible — and while
    // locked, the badge below stays on screen so the state is never a guess.
    val toggleGestureLock = gestureLockToggle(gestureLocked, onToggleGestureLock)
    // Slide over the picture for brightness (left) / volume (right) — fullscreen only, so
    // windowed the same drag still minimises the player. See videoAdjustmentGestures.
    // The same flag decides whether the stage claims the window brightness at all.
    // The gesture lock takes the drags away entirely: locked, they do nothing.
    val gestures = rememberVideoGestures(fullscreen, state.castVolume)
    Box(
        modifier = sizing
            .background(Color.Black)
            // Ahead of `combinedClickable`: the tap detector claims the pointer stream first
            // otherwise, and a vertical drag never reaches the adjustment gestures.
            .videoAdjustmentGestures(gestures, enabled = fullscreen && !gestureLocked)
            .holdToLock(enabled = fullscreen && !gestureLocked, onHold = toggleGestureLock)
            .reportVideoBounds(LocalVideoBounds.current)
            .testTag(VIDEO_STAGE_TAG)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = toggleControls,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // Inline, the stage is already the video's shape, so the surface fills it.
        // Fullscreen the stage fills the (wider) screen, so the surface is constrained to
        // the video's aspect and letterboxed — else the surface stretches the picture.
        StagePicture(
            player = player,
            onCastDevice = state.onCastDevice,
            modifier = if (fullscreen || landscapeCap != null) {
                Modifier.aspectRatio(aspect ?: DEFAULT_VIDEO_ASPECT_RATIO, matchHeightConstraintsFirst = true)
            } else {
                Modifier.matchParentSize()
            },
        )
        OverPicture(state, player, controlsVisible)
        gestures.feedback?.let { AdjustmentReadout(it, modifier = Modifier.align(Alignment.Center)) }
        if (fullscreen && gestureLocked) {
            GestureLockBadge(Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
        }
        AnimatedVisibility(
            visible = controlsVisible && !gestureLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.matchParentSize(),
        ) {
            Box(Modifier.fillMaxSize().noInputWhileHiding({ controlsVisible }, showControls, swallowedWhileHiding)) {
                VideoControlsOverlay(
                    state = state,
                    settings = settings,
                    fullscreen = fullscreen,
                    onToggleFullscreen = onToggleFullscreen,
                    onDismiss = onDismiss,
                    onMore = onMore,
                    onTogglePlayPause = onTogglePlayPause,
                    onSeekTo = onSeekTo,
                    onSeekBackward = onSeekBackward,
                    onSeekForward = onSeekForward,
                    bufferAhead = bufferAhead,
                    controlsShown = { controlsVisible },
                )
            }
        }
        if (fullscreen && gestureLocked) {
            GestureLockOverlay(onUnlock = toggleGestureLock, modifier = Modifier.matchParentSize())
        }
    }
}

/**
 * What locking does to the stage besides the sheet: the controls go away as the lock
 * lands (they are not left showing under it), and back is ignored while it is on —
 * leaving fullscreen is an interaction too, and the corner hold is the only way out.
 * Lifted out of [VideoStageWithControls] like the helpers below (detekt's size limits).
 */
@Composable
private fun GestureLockEffects(fullscreen: Boolean, gestureLocked: Boolean, hideControls: () -> Unit) {
    LaunchedEffect(gestureLocked) {
        if (gestureLocked) hideControls()
    }
    if (fullscreen && gestureLocked) {
        BackHandler { Diag.log("gesturelock", "back pressed while the screen is locked; ignored") }
    }
}

/**
 * The windowed stage's height cap, so a landscape video leaves room for the details
 * below it; fullscreen is never capped. Lifted out of [VideoStageWithControls] with its
 * log line unchanged (the stage outgrew detekt's LongMethod/CyclomaticComplexMethod).
 */
@Composable
private fun rememberLandscapeStageCap(fullscreen: Boolean, aspect: Float?): Dp? {
    val window = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val cap = if (fullscreen) {
        null
    } else {
        landscapeStageCap(window.width / density.density, window.height / density.density, aspect)?.dp
    }
    LaunchedEffect(cap) {
        val windowDp = "${(window.width / density.density).toInt()}x${(window.height / density.density).toInt()}dp"
        val what = cap?.let { "capped at ${it.value.toInt()}dp so the details show" } ?: "full size"
        Diag.log("fullscreen", "windowed stage $what [window=$windowDp aspect=$aspect]")
    }
    return cap
}

/**
 * The gesture lock's hold action: flips the lock and toasts the state it lands
 * in. [gestureLocked] is the state before the flip, so a locked stage toasts "off" —
 * the hold itself is invisible, and the toast is the only confirmation it happened.
 */
@Composable
private fun gestureLockToggle(gestureLocked: Boolean, onToggleGestureLock: () -> Unit): () -> Unit {
    val context = LocalContext.current
    return {
        onToggleGestureLock()
        Toast.makeText(
            context,
            if (gestureLocked) R.string.gesture_lock_off else R.string.gesture_lock_on,
            Toast.LENGTH_LONG,
        ).show()
    }
}

/**
 * The pill that says the screen is locked. It stays up the whole time the lock is on —
 * not just at the toggle — because the lock outlives the video, the fullscreen session
 * and the app itself, so whoever picks the tablet up next can see the screen is locked
 * instead of fighting it. While locked it is also the only thing at the top of the
 * picture: the controls, title included, cannot be summoned, so it covers nothing.
 */
@Composable
private fun GestureLockBadge(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.gesture_lock_badge),
        color = Color.White,
        style = MaterialTheme.typography.labelLarge,
        modifier = modifier
            .background(Color.Black.copy(alpha = GESTURE_LOCK_BADGE_ALPHA), RoundedCornerShape(percent = 50))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(GESTURE_LOCK_BADGE_TAG),
    )
}

internal const val GESTURE_LOCK_BADGE_TAG = "gesture-lock-badge"
private const val GESTURE_LOCK_BADGE_ALPHA = 0.6f
private const val GESTURE_LOCK_HOLD_MS = 3_000L
private val UNLOCK_CORNER_SIZE = 72.dp

/**
 * The padlock's way on: a press on the picture that is still down, and has not
 * drifted past the touch slop, after [GESTURE_LOCK_HOLD_MS]. Observed in the Initial
 * pass and never consumed, so taps, drags and the controls see every touch exactly as
 * before — a press that lifts or wanders sooner is just a press, and a plain
 * long-press does nothing. The wait mirrors the kid lock's unlock corner
 * (KidLockedStage): still down when the timeout runs out means the hold landed.
 *
 * Keyed on [Unit] rather than the callback: while this is attached the stage is
 * unlocked, so the callback means the same thing whichever recomposition supplied
 * it, and attaching and detaching follow the lock state through [enabled].
 */
private fun Modifier.holdToLock(enabled: Boolean, onHold: () -> Unit): Modifier =
    if (!enabled) {
        this
    } else {
        pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val drifted = withTimeoutOrNull(GESTURE_LOCK_HOLD_MS) { watchHold(down) }
                if (drifted == null) onHold()
            }
        }
    }

/** True if the press lifted or drifted; the caller's timeout turns "still down" into null. */
private suspend fun AwaitPointerEventScope.watchHold(down: PointerInputChange): Boolean {
    var change: PointerInputChange? = down
    var drifted = false
    while (change != null && change.pressed && !drifted) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        change = event.changes.firstOrNull { it.id == down.id }
        drifted = change != null &&
            (change.position - down.position).getDistance() > viewConfiguration.touchSlop
    }
    return drifted
}

/**
 * The locked stage's skin: a sheet over the whole picture that takes every touch and
 * does nothing with it, so nothing under it — the controls, the seek bar, the
 * brightness and volume drags — can be reached while the lock is on. The one hole is
 * the top-left corner, where a 3-second hold switches the lock off.
 */
@Composable
private fun GestureLockOverlay(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.gesture_lock)
    Box(
        modifier = modifier
            .semantics { contentDescription = label }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    swallowRestOfGesture(down)
                }
            },
    ) {
        GestureLockUnlockCorner(onUnlock, Modifier.align(Alignment.TopStart))
    }
}

private suspend fun AwaitPointerEventScope.swallowRestOfGesture(down: PointerInputChange) {
    var change: PointerInputChange? = down
    while (change != null && change.pressed) {
        val event = awaitPointerEvent()
        event.changes.forEach { it.consume() }
        change = event.changes.firstOrNull { it.id == down.id }
    }
}

/**
 * The padlock's only way off, mirroring the kid lock's unlock corner: a press in the
 * top-left corner still down after [GESTURE_LOCK_HOLD_MS]. The corner is small and
 * unmarked on purpose — the toast at lock time says where it is — because a hold
 * anywhere on the picture could be made by the child the lock is set for.
 */
@Composable
private fun GestureLockUnlockCorner(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(UNLOCK_CORNER_SIZE)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    val lifted = withTimeoutOrNull(GESTURE_LOCK_HOLD_MS) { waitForUpOrCancellation() != null }
                    if (lifted == null) onUnlock()
                }
            },
    )
}

/** The scrim + white controls drawn over the video when they're visible. */
@Composable
private fun VideoControlsOverlay(
    state: PlaybackState,
    settings: VideoSettings,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (SeekAsk) -> Unit,
    onSeekBackward: () -> Unit,
    onSeekForward: () -> Unit,
    bufferAhead: State<BufferAhead?>,
    onMore: (() -> Unit)?,
    controlsShown: () -> Boolean,
) {
    // White content over a dark scrim so controls read against any frame.
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = SCRIM_ALPHA)),
        ) {
            // Fullscreen hides the app chrome, so its close button would strand the
            // user; the fullscreen-exit button (bottom-end) is the way back out.
            if (!fullscreen) {
                IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopStart)) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close))
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth(FULLSCREEN_TITLE_WIDTH)
                        .padding(start = 16.dp, top = 12.dp),
                ) {
                    LiveBadge(state.itemId, state.contentKind, Modifier.padding(end = 8.dp))
                    Text(
                        text = state.title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.testTag(FULLSCREEN_TITLE_TAG),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.align(Alignment.TopEnd)) {
                if (!fullscreen) PlayerTopActions(onMore, onDark = true)
                VideoSettingsControls(settings)
            }
            TransportControls(
                state,
                onTogglePlayPause,
                onSeekBackward,
                onSeekForward,
                modifier = Modifier.align(Alignment.Center),
            )
            OverlaySeekBar(
                state = state,
                onSeekTo = onSeekTo,
                bufferAhead = bufferAhead,
                onVideo = SeekBarOnVideo(fullscreen, controlsShown),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 12.dp, end = 48.dp, bottom = 8.dp),
            )
            IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier.align(Alignment.BottomEnd),
            ) {
                val icon = if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen
                val desc = if (fullscreen) R.string.fullscreen_exit else R.string.fullscreen_enter
                Icon(icon, contentDescription = stringResource(desc))
            }
        }
    }
}

private val CUES_BOTTOM = 12.dp
private const val FULLSCREEN_TITLE_WIDTH = 0.6f
internal const val FULLSCREEN_TITLE_TAG = "fullscreen-title"
internal const val VIDEO_STAGE_TAG = "video-stage"
private val CUES_BOTTOM_WITH_CONTROLS = 56.dp

private const val CONTROLS_AUTOHIDE_MS = 3_000L
private const val SCRIM_ALPHA = 0.35f
private val PORTRAIT_STAGE_HEIGHT = 460.dp

@Composable
private fun OverlaySeekBar(
    state: PlaybackState,
    onSeekTo: (SeekAsk) -> Unit,
    bufferAhead: State<BufferAhead?>,
    onVideo: SeekBarOnVideo,
    modifier: Modifier,
) {
    SeekBar(state = state, onSeekTo = onSeekTo, bufferAhead = bufferAhead.value, modifier = modifier, onVideo = onVideo)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun StagePicture(player: Player, onCastDevice: Boolean, modifier: Modifier) {
    key(onCastDevice) {
        VideoSurface(player = player, modifier = modifier)
    }
}
