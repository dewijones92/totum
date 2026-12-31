package com.dewijones92.totum.parts

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.pins.HomeScreenShortcuts
import com.dewijones92.totum.ui.common.MoreAction
import com.dewijones92.totum.ui.common.MoreItem
import com.dewijones92.totum.ui.common.rememberTelling

internal fun interface PartHomePinner {
    fun requestPin(part: TotumPart, locked: Boolean): Boolean
}

internal class PartHomePinning(
    val canPin: Boolean,
    val pin: PartHomePinner,
)

internal val LocalPartHomePinning = staticCompositionLocalOf<PartHomePinning?> { null }

internal val LocalPartOnScreen = staticCompositionLocalOf<TotumPart?> { null }

@Composable
internal fun rememberPartHomePinning(): PartHomePinning {
    LocalPartHomePinning.current?.let { return it }
    val context = LocalContext.current
    return remember(context) {
        val shortcuts = HomeScreenShortcuts(context)
        PartHomePinning(
            canPin = shortcuts.canPin,
            pin = PartHomePinner { part, locked -> shortcuts.requestPin(context.doorOf(part, locked)) },
        )
    }
}

/** The page of [part]: its title row offers the icon for the home screen. */
@Composable
internal fun PartOnScreen(part: TotumPart?, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalPartOnScreen provides part, content = content)

@Composable
internal fun PartOnScreenAction() {
    LocalPartOnScreen.current?.let { MoreAction(homeScreenItems(it)) }
}

@Composable
internal fun PartPinButton(
    part: TotumPart,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val pinning = rememberPartHomePinning()
    if (!pinning.canPin) return
    val telling = rememberTelling()
    val noIcons = stringResource(R.string.part_home_not)
    val name = LocalResources.current.nameOf(part)
    IconButton(
        onClick = {
            if (onClick != null) {
                Diag.log(PartDoors.TAG, "dewidebug pin button tapped on ${part.key}: opening home-screen choices")
                onClick()
            } else {
                Diag.log(PartDoors.TAG, "dewidebug pin button tapped on ${part.key}: requesting home-screen icon")
                if (!pinning.pin.requestPin(part, false)) telling.failed(noIcons, PartDoors.TAG)
            }
        },
        modifier = modifier.testTag(partPinButtonTag(part)),
    ) {
        Icon(
            Icons.Outlined.AddToHomeScreen,
            contentDescription = stringResource(R.string.part_pin_button_description, name),
            tint = tint,
        )
    }
}

@Composable
internal fun homeScreenItems(part: TotumPart): List<MoreItem> {
    val pinning = rememberPartHomePinning()
    val telling = rememberTelling()
    val noIcons = stringResource(R.string.part_home_not)
    fun put(locked: Boolean) {
        if (!pinning.pin.requestPin(part, locked)) telling.failed(noIcons, PartDoors.TAG)
    }
    return listOfNotNull(
        MoreItem(stringResource(R.string.part_home), Icons.Outlined.AddToHomeScreen, partHomeTag(part)) { put(false) },
        MoreItem(stringResource(R.string.part_home_locked), Icons.Outlined.Lock, PART_HOME_LOCKED_TAG) { put(true) }
            .takeIf { part == TotumPart.KIDS_CORNER },
    )
}

internal fun partHomeTag(part: TotumPart): String = "part-home-${part.key}"

internal fun partPinButtonTag(part: TotumPart): String = "part-pin-${part.key}"

const val PART_HOME_LOCKED_TAG: String = "part-home-locked"
