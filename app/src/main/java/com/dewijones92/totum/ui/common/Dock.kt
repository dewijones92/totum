package com.dewijones92.totum.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.navigation.TopLevelDestination
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.queue.Starting
import com.dewijones92.totum.ui.player.LocalPlayerDestination
import com.dewijones92.totum.ui.player.PlayerDestinationTheme
import com.dewijones92.totum.ui.player.destinationFrame

@Composable
fun Dock(
    state: PlaybackState?,
    starting: Starting?,
    selected: TopLevelDestination,
    onSelect: (TopLevelDestination) -> Unit,
    onTogglePlayPause: () -> Unit,
    onExpand: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
    badges: Map<TopLevelDestination, Int> = emptyMap(),
) {
    CountRecompositions("dock")
    Surface(
        shape = RoundedCornerShape(DOCK_CORNER),
        color = dockColor(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = DOCK_BORDER_ALPHA)),
        shadowElevation = DOCK_SHADOW,
        modifier = modifier
            .navigationBarsPadding()
            .padding(start = DOCK_GUTTER, end = DOCK_GUTTER, bottom = DOCK_GUTTER)
            .fillMaxWidth(),
    ) {
        Column {
            if (state == null && starting != null) {
                StartingBar(starting)
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DOCK_BORDER_ALPHA),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            state?.let {
                val destination = LocalPlayerDestination.current
                PlayerDestinationTheme(destination) {
                    MiniPlayerBar(
                        state = it,
                        starting = starting,
                        onTogglePlayPause = onTogglePlayPause,
                        onExpand = onExpand,
                        onSkipNext = onSkipNext,
                        modifier = Modifier.destinationFrame(destination),
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DOCK_BORDER_ALPHA),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            DockNavigation(selected, onSelect, badges)
        }
    }
}

@Composable
internal fun dockColor(): Color {
    val scheme = MaterialTheme.colorScheme
    return if (isDarkSurface()) scheme.surfaceContainerHigh else scheme.surfaceContainerLowest
}

@Composable
private fun DockNavigation(
    selected: TopLevelDestination,
    onSelect: (TopLevelDestination) -> Unit,
    badges: Map<TopLevelDestination, Int>,
) {
    val names = TopLevelDestination.entries.map { stringResource(it.labelRes) }
    val asked = MaterialTheme.typography.labelMedium
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)) {
        val fitting = rememberOneSizeForAll(names, asked, maxWidth / names.size)
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.fillMaxWidth().selectableGroup(),
        ) {
            TopLevelDestination.entries.forEachIndexed { at, destination ->
                val item = @Composable { modifier: Modifier ->
                    DockItem(
                        destination = destination,
                        name = names[at],
                        nameStyle = fitting,
                        selected = destination == selected,
                        onClick = { onSelect(destination) },
                        modifier = modifier,
                        badge = badges[destination] ?: 0,
                    )
                }
                if (fitting == asked) {
                    item(Modifier.weight(1f))
                } else {
                    LargeOnALongPress(names[at], Modifier.weight(1f)) { item(Modifier.fillMaxWidth()) }
                }
            }
        }
    }
}

@Composable
private fun DockItem(
    destination: TopLevelDestination,
    name: String,
    nameStyle: TextStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: Int = 0,
) {
    val scheme = MaterialTheme.colorScheme
    val pill by animateColorAsState(if (selected) scheme.primary else Color.Transparent, label = "dock-pill")
    val iconTint by animateColorAsState(
        if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        label = "dock-icon"
    )
    val labelTint by animateColorAsState(
        if (selected) scheme.primary else scheme.onSurfaceVariant,
        label = "dock-label"
    )
    // A hair larger when selected — the filled/outlined swap alone is a small
    // signal, and animating the size makes which tab you are on readable at a
    // glance rather than something you have to look for.
    val scale by animateFloatAsState(if (selected) SELECTED_SCALE else 1f, label = "dock-scale")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .padding(vertical = 2.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .pulsing(badge > 0, badge)
                .size(width = PILL_WIDTH, height = PILL_HEIGHT)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .background(
                    if (badge > 0 && !selected) scheme.tertiaryContainer else pill,
                    RoundedCornerShape(PILL_HEIGHT / 2)
                ),
        ) {
            Icon(
                imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                contentDescription = null,
                tint = iconTint,
            )
            if (badge > 0) {
                Text(
                    text = stringResource(R.string.dock_badge_new, badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onError,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .background(scheme.error, RoundedCornerShape(PILL_HEIGHT / 2))
                        .padding(horizontal = 4.dp)
                        .testTag("dock-badge-${destination.name}"),
                )
            }
        }
        Text(
            text = name,
            style = nameStyle,
            color = labelTint,
            softWrap = false,
            maxLines = 1,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

private val DOCK_CORNER = 28.dp
private val DOCK_GUTTER = 10.dp
private val DOCK_SHADOW = 12.dp
private const val DOCK_BORDER_ALPHA = 0.7f
private val PILL_WIDTH = 56.dp
private val PILL_HEIGHT = 32.dp

/** Enough to notice, not enough to jump. */
private const val SELECTED_SCALE = 1.06f
