package com.dewijones92.totum.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.ui.cast.LocalScreenControl
import com.dewijones92.totum.ui.common.LocalMoments

@Composable
internal fun BoxScope.FullscreenControlsPanelLayer(
    visible: Boolean,
    controls: PlayerSurfaceControls?,
    hasLock: Boolean,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.matchParentSize(),
    ) {
        controls?.let { FullscreenControlsSheet(it, hasLock, onDismiss) }
    }
}

@Composable
internal fun FullscreenControlsButton(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onOpen,
        modifier = modifier.testTag(FULLSCREEN_CONTROLS_BUTTON_TAG),
    ) {
        Icon(
            imageVector = Icons.Outlined.Tune,
            contentDescription = stringResource(R.string.fullscreen_controls),
        )
    }
}

@Composable
internal fun FullscreenControlsSheet(
    controls: PlayerSurfaceControls,
    hasLock: Boolean,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val trailAround = LocalTrail.current?.around?.collectAsStateWithLifecycle()?.value
    val screenTargets = LocalScreenControl.current?.screens?.collectAsStateWithLifecycle()?.value
    val availability = controls.availability(
        hasTrail = trailAround?.back != null || trailAround?.forward != null,
        hasMoments = LocalMoments.current != null,
        hasScreenTargets = screenTargets?.present?.isNotEmpty() == true,
        hasLock = hasLock,
    )
    val groups = visibleFullscreenGroups(availability)
    val headerControls = fullscreenSheetHeaderControls()
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = SHEET_SCRIM_ALPHA))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .testTag(FULLSCREEN_CONTROLS_SCRIM_TAG),
        )
        Surface(
            shape = RoundedCornerShape(topStart = PANEL_CORNER, bottomStart = PANEL_CORNER),
            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = PANEL_SURFACE_ALPHA),
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = PANEL_ELEVATION,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(start = PANEL_MIN_SIDE_GAP)
                .widthIn(max = PANEL_MAX_WIDTH)
                .fillMaxWidth()
                .fillMaxHeight()
                .pointerInput(Unit) { detectTapGestures {} }
                .testTag(FULLSCREEN_CONTROLS_SHEET_TAG),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .displayCutoutPadding()
                    .padding(horizontal = PANEL_PADDING, vertical = PANEL_VERTICAL_PADDING),
            ) {
                SheetHeader(headerControls, controls, onDismiss)
                HorizontalDivider(modifier = Modifier.padding(vertical = HEADER_DIVIDER_GAP))
                Column(
                    verticalArrangement = Arrangement.spacedBy(GROUP_GAP),
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = PANEL_BOTTOM_PADDING),
                ) {
                    groups.forEach { (group, items) ->
                        SheetControlGroup(group, items, controls, onDismiss)
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetHeader(
    headerControls: List<PlayerControl>,
    controls: PlayerSurfaceControls,
    onDismiss: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(R.string.fullscreen_controls),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.weight(1f))
        headerControls.forEach { control ->
            RenderPlayerControl(control, controls, onCloseSheet = onDismiss)
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag(FULLSCREEN_CONTROLS_CLOSE_TAG),
        ) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close))
        }
    }
}

@Composable
private fun SheetControlGroup(
    group: FullscreenControlGroup,
    items: List<PlayerControl>,
    controls: PlayerSurfaceControls,
    onDismiss: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(GROUP_ITEMS_GAP),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(FULLSCREEN_CONTROLS_GROUP_TAG_PREFIX + group.name),
    ) {
        Text(
            text = stringResource(group.labelRes),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (group) {
            FullscreenControlGroup.CHAPTERS -> {
                items.forEach { control ->
                    RenderPlayerControl(control, controls, onCloseSheet = onDismiss)
                }
            }
            FullscreenControlGroup.ACTIONS -> {
                val wide = items.filter { it == SheetActionControl.WATCH_ACTIONS }
                val tiles = items.filter { it != SheetActionControl.WATCH_ACTIONS }
                wide.forEach { control ->
                    RenderPlayerControl(control, controls, onCloseSheet = onDismiss)
                }
                if (tiles.isNotEmpty()) {
                    CompactControlFlow(tiles, controls, onDismiss)
                }
            }
            FullscreenControlGroup.SOUND_AND_SPEED,
            FullscreenControlGroup.PICTURE_AND_CAPTIONS,
            FullscreenControlGroup.PLAYBACK_AND_TOOLS,
            -> CompactControlFlow(items, controls, onDismiss)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactControlFlow(
    items: List<PlayerControl>,
    controls: PlayerSurfaceControls,
    onDismiss: () -> Unit,
) {
    CompositionLocalProvider(LocalCompactTiles provides true) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(TILE_GAP),
            verticalArrangement = Arrangement.spacedBy(TILE_GAP),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items.forEach { control ->
                RenderPlayerControl(control, controls, onCloseSheet = onDismiss)
            }
        }
    }
}

internal const val FULLSCREEN_CONTROLS_BUTTON_TAG = "fullscreen-controls-button"
internal const val FULLSCREEN_CONTROLS_SHEET_TAG = "fullscreen-controls-sheet"
internal const val FULLSCREEN_CONTROLS_SCRIM_TAG = "fullscreen-controls-scrim"
internal const val FULLSCREEN_CONTROLS_CLOSE_TAG = "fullscreen-controls-close"
internal const val FULLSCREEN_CONTROLS_GROUP_TAG_PREFIX = "fullscreen-controls-group:"

private const val SHEET_SCRIM_ALPHA = 0.45f
private const val PANEL_SURFACE_ALPHA = 0.96f
private val PANEL_CORNER = 24.dp
private val PANEL_ELEVATION = 6.dp
private val PANEL_MIN_SIDE_GAP = 32.dp
private val PANEL_MAX_WIDTH = 420.dp
private val PANEL_PADDING = 16.dp
private val PANEL_VERTICAL_PADDING = 12.dp
private val PANEL_BOTTOM_PADDING = 16.dp
private val HEADER_DIVIDER_GAP = 8.dp
private val GROUP_GAP = 16.dp
private val GROUP_ITEMS_GAP = 8.dp
private val TILE_GAP = 8.dp
