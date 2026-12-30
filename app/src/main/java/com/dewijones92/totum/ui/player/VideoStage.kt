package com.dewijones92.totum.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import com.dewijones92.totum.ui.common.KeepMessagesAbove
import com.dewijones92.totum.ui.common.LiveBadge
import com.dewijones92.totum.ui.common.VideoSurface
import kotlinx.coroutines.delay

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
private fun BoxScope.OverPicture(state: PlaybackState, player: Player, controlsVisible: Boolean, fullscreen: Boolean) {
    KeepMessagesAbove(SEEK_BAR_AND_BUTTONS, shown = fullscreen && controlsVisible)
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
    lock: GestureLockControls? = null,
    controls: PlayerSurfaceControls? = null,
) {
    CountRecompositions("stage")
    val gestureLocked = lock?.locked == true
    var controlsVisible by remember { mutableStateOf(true) }
    val unlockedFullscreen = fullscreen && !gestureLocked
    val controlsShown = controlsVisible && !gestureLocked
    val panel = rememberFullscreenControlsPanelState(fullscreen, gestureLocked)
    // Locked, the controls can neither be summoned nor left showing: the toggles go
    // quiet, the lock hides them as it lands, and the sheet below takes every touch.
    val toggleControls = { if (!gestureLocked) controlsVisible = !controlsVisible }
    val showControls = { if (!gestureLocked) controlsVisible = true }
    val swallowedWhileHiding = remember { SwallowedWhileHiding() }
    val bufferAhead = remember { mutableStateOf<BufferAhead?>(null) }
    BufferAheadProbe(state) { bufferAhead.value = it }
    val swipes = rememberSwipesSwitch()
    AutoHideControls(controlsVisible, state.isPlaying, held = swipes.hold.touched || panel.open) {
        controlsVisible = false
    }
    val aspect = state.videoAspectRatio
    val landscapeCap = rememberLandscapeStageCap(fullscreen, aspect)
    val sizing = Modifier.stageSizing(aspect, fullscreen, landscapeCap)
    // Slide over the picture for brightness (left) / volume (right) — fullscreen only, so
    // windowed the same drag still minimises the player. See videoAdjustmentGestures.
    // The same flag decides whether the stage claims the window brightness at all.
    // The gesture lock takes the drags away entirely: locked, they do nothing.
    val gestures = rememberVideoGestures(fullscreen, state.castVolume)
    val swipesOff by rememberUpdatedState(lock?.swipesOff == true)
    Box(sizing) {
        GestureLockStage(
            lock = lock,
            hideControls = {
                controlsVisible = false
                panel.closeSilently()
            },
            isAnotherHold = { id -> panel.open || swipes.hold.isHeldBy(id) },
            modifier = Modifier.fillMaxSize().stageInteraction(
                gestures = gestures,
                allowSwipes = unlockedFullscreen && !panel.open,
                swipesOff = { swipesOff },
                onClick = toggleControls,
            ),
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
            OverPicture(state, player, controlsVisible, fullscreen)
            gestures.feedback?.let { AdjustmentReadout(it, modifier = Modifier.align(Alignment.Center)) }
            StageOverlayLayer(controlsShown, { controlsVisible }, showControls, swallowedWhileHiding) {
                VideoControlsOverlay(
                    state = state,
                    settings = settings,
                    fullscreen = fullscreen,
                    onToggleFullscreen = onToggleFullscreen,
                    onDismiss = onDismiss,
                    onTogglePlayPause = onTogglePlayPause,
                    onSeekTo = onSeekTo,
                    onSeekBackward = onSeekBackward,
                    onSeekForward = onSeekForward,
                    bufferAhead = bufferAhead,
                    onMore = onMore,
                    controlsShown = { controlsVisible },
                    lock = lock,
                    swipes = swipes,
                    onOpenControls = controls?.let { { panel.open(state.itemId.value) } },
                )
            }
            SwipesSwitchWords(lock, swipes)
        }
        FullscreenControlsPanelLayer(
            visible = unlockedFullscreen && panel.open,
            controls = controls,
            hasLock = lock != null,
            onDismiss = { panel.close(state.itemId.value) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.stageInteraction(
    gestures: VideoGestureState,
    allowSwipes: Boolean,
    swipesOff: () -> Boolean,
    onClick: () -> Unit,
): Modifier = background(Color.Black)
    // Ahead of `combinedClickable`: the tap detector claims the pointer stream first
    // otherwise, and a vertical drag never reaches the adjustment gestures.
    .videoAdjustmentGestures(gestures, enabled = allowSwipes, swipesOff = swipesOff)
    .reportVideoBounds(LocalVideoBounds.current)
    .testTag(VIDEO_STAGE_TAG)
    .combinedClickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick,
    )

@Composable
private fun BoxScope.StageOverlayLayer(
    visible: Boolean,
    controlsVisible: () -> Boolean,
    showControls: () -> Unit,
    swallowedWhileHiding: SwallowedWhileHiding,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.matchParentSize(),
    ) {
        Box(Modifier.fillMaxSize().noInputWhileHiding(controlsVisible, showControls, swallowedWhileHiding)) {
            content()
        }
    }
}

/** Hides the controls a while into playback; a toggle, or a hold on one of them ending, starts the wait again. */
@Composable
internal fun AutoHideControls(shown: Boolean, playing: Boolean, held: Boolean, hide: () -> Unit) {
    val hideNow by rememberUpdatedState(hide)
    LaunchedEffect(shown, playing, held) {
        if (shown && playing && !held) {
            delay(CONTROLS_AUTOHIDE_MS)
            hideNow()
        }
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
    lock: GestureLockControls?,
    swipes: SwipesSwitch,
    onOpenControls: (() -> Unit)?,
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
                if (fullscreen && onOpenControls != null) FullscreenControlsButton(onOpenControls)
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
                    .padding(start = 12.dp, end = CORNER_BUTTON * (if (lock == null) 1 else 3), bottom = 8.dp),
            )
            StageCornerButtons(fullscreen, onToggleFullscreen, lock, swipes, Modifier.align(Alignment.BottomEnd))
        }
    }
}

private val CUES_BOTTOM = 12.dp
private val CORNER_BUTTON = 48.dp
private const val FULLSCREEN_TITLE_WIDTH = 0.6f
internal const val FULLSCREEN_TITLE_TAG = "fullscreen-title"
internal const val VIDEO_STAGE_TAG = "video-stage"
private val CUES_BOTTOM_WITH_CONTROLS = 56.dp

/** Up to where the bottom controls take a touch, which is higher than they are drawn. */
private val SEEK_BAR_AND_BUTTONS = 68.dp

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
