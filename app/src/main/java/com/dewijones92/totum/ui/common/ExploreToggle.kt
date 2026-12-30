package com.dewijones92.totum.ui.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.data.targets.PlayerFeature
import com.dewijones92.totum.playback.ExploreMode
import com.dewijones92.totum.ui.player.unavailableReason

internal val LocalExploreMode = staticCompositionLocalOf<ExploreMode?> { null }

@Composable
fun ExploreToggle(from: String, modifier: Modifier = Modifier) {
    val item = exploreItem(from) ?: return
    val on = item.on == true
    IconToggleButton(
        checked = on,
        enabled = item.whyNot == null,
        onCheckedChange = { item.onClick() },
        modifier = modifier.testTag(item.tag).semantics { item.whyNot?.let { stateDescription = it } },
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = item.description,
            tint = if (on) MaterialTheme.colorScheme.primary else LocalContentColor.current,
        )
    }
}

@Composable
internal fun exploreItem(from: String): MoreItem? {
    val explore = LocalExploreMode.current ?: return null
    val on by explore.on.collectAsStateWithLifecycle()
    val telling = rememberTelling()
    val saidOn = stringResource(R.string.explore_on)
    val saidOff = stringResource(R.string.explore_off)
    return MoreItem(
        label = stringResource(R.string.explore_toggle),
        icon = if (on) Icons.Filled.Explore else Icons.Outlined.Explore,
        tag = "$EXPLORE_TOGGLE_TAG:$from",
        on = on,
        whyNot = unavailableReason(PlayerFeature.EXPLORE),
        description = stringResource(R.string.explore_toggle_description),
    ) {
        explore.set(!on, from)
        telling.wentWell(if (on) saidOff else saidOn, "explore")
    }
}

const val EXPLORE_TOGGLE_TAG = "explore-toggle"
