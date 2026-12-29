package com.dewijones92.totum.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.ui.common.CheckedOptionsMenu
import com.dewijones92.totum.ui.queue.readableOn

internal val LocalCompactTiles = staticCompositionLocalOf { false }

internal val LocalTileAccent = staticCompositionLocalOf<Color?> { null }

@OptIn(ExperimentalFoundationApi::class)
@Suppress("CyclomaticComplexMethod")
@Composable
internal fun ControlTile(
    icon: ImageVector,
    label: String,
    value: String?,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onToggle: ((Boolean) -> Unit)? = null,
    iconDescription: String? = null,
    shortLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
    description: String? = null,
    disabledReason: String? = null,
    isOn: Boolean = active,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = LocalTileAccent.current
    val container by animateColorAsState(
        if (active) accent ?: scheme.primaryContainer else scheme.surfaceContainerHigh.copy(alpha = IDLE_TILE_ALPHA),
        label = "tile-container",
    )
    val content = if (active) accent?.readableOn() ?: scheme.onPrimaryContainer else scheme.onSurface
    if (disabledReason != null) {
        DisabledTile(icon, label, shortLabel, disabledReason, modifier)
        return
    }
    val interaction = when {
        onToggle != null -> Modifier.toggleable(value = isOn, role = Role.Switch, onValueChange = onToggle)
        onClick != null && onLongClick != null -> Modifier.combinedClickable(
            role = Role.Button,
            onClick = onClick,
            onLongClick = onLongClick,
            onLongClickLabel = longClickLabel,
        )
        onClick != null -> Modifier.clickable(role = Role.Button, onClick = onClick)
        else -> Modifier
    }
    if (LocalCompactTiles.current) {
        val name = shortLabel ?: label
        CompactTile(
            icon,
            value?.let { "$name · $it" } ?: name,
            active,
            modifier = modifier,
            interaction = interaction.semantics {
                contentDescription = description ?: label
                value?.let { stateDescription = it }
            }
        )
        return
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = container,
        contentColor = content,
        modifier = modifier.heightIn(min = TILE_MIN_HEIGHT),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = interaction
                .let { described -> description?.let { described.semantics { contentDescription = it } } ?: described }
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = if (active) scheme.primary else Color.Transparent,
                contentColor = if (active) scheme.onPrimary else scheme.onSurfaceVariant,
                modifier = Modifier.size(ICON_BUBBLE),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = iconDescription, modifier = Modifier.size(20.dp))
                }
            }
            Column(modifier = Modifier.padding(start = 10.dp)) {
                Text(text = label, style = MaterialTheme.typography.labelLarge)
                value?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (active) content else scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DisabledTile(
    icon: ImageVector,
    label: String,
    shortLabel: String?,
    reason: String,
    modifier: Modifier,
) {
    ControlTile(
        icon = icon,
        label = label,
        value = reason,
        active = false,
        shortLabel = shortLabel,
        modifier = modifier
            .alpha(DISABLED_TILE_ALPHA)
            .semantics {
                disabled()
                stateDescription = reason
            }
            .testTag(DISABLED_TILE_TAG_PREFIX + label),
    )
}

@Composable
private fun CompactTile(
    icon: ImageVector,
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    interaction: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = LocalTileAccent.current
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (active) accent ?: scheme.primaryContainer else scheme.surfaceContainerHigh,
        contentColor = if (active) accent?.readableOn() ?: scheme.onPrimaryContainer else scheme.onSurface,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = interaction.padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text = text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
internal fun onOrOff(isOn: Boolean): String = stringResource(if (isOn) R.string.control_on else R.string.control_off)

/** [note] stands where the state does, and says it too. A switch that is on is not [lit] where it counts for nothing. */
@Composable
internal fun ToggleTile(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    shortLabel: String? = null,
    disabledReason: String? = null,
    note: String? = null,
    lit: Boolean = checked,
) {
    val state = onOrOff(checked)
    ControlTile(
        icon = icon,
        label = label,
        value = note ?: detail?.let { "$state · $it" } ?: state,
        active = lit,
        onToggle = onCheckedChange,
        modifier = modifier,
        shortLabel = shortLabel,
        disabledReason = disabledReason,
        isOn = checked,
    )
}

@Composable
internal fun <T> PickerTile(
    icon: ImageVector,
    label: String,
    current: T,
    options: List<T>,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    active: Boolean,
    modifier: Modifier = Modifier,
    shortLabel: String? = null,
    disabledReason: String? = null,
    note: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        ControlTile(
            icon = icon,
            label = label,
            value = note ?: optionLabel(current),
            active = active,
            onClick = { open = true },
            iconDescription = label,
            modifier = if (LocalCompactTiles.current) Modifier else Modifier.fillMaxSize(),
            shortLabel = shortLabel,
            disabledReason = disabledReason,
        )
        CheckedOptionsMenu(
            expanded = open,
            onDismiss = { open = false },
            options = options,
            current = current,
            label = optionLabel,
            onSelect = onSelect,
        )
    }
}

private val TILE_MIN_HEIGHT = 64.dp
private val ICON_BUBBLE = 36.dp
private const val IDLE_TILE_ALPHA = 0.75f
private const val DISABLED_TILE_ALPHA = 0.6f
internal const val DISABLED_TILE_TAG_PREFIX = "disabled-tile:"
