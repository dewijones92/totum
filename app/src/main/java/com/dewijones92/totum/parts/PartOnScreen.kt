package com.dewijones92.totum.parts

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.pins.HomeScreenShortcuts
import com.dewijones92.totum.ui.common.MoreAction
import com.dewijones92.totum.ui.common.MoreItem
import com.dewijones92.totum.ui.common.rememberTelling

internal val LocalPartOnScreen = staticCompositionLocalOf<TotumPart?> { null }

/** The page of [part]: its title row offers the icon for the home screen. */
@Composable
internal fun PartOnScreen(part: TotumPart?, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalPartOnScreen provides part, content = content)

@Composable
internal fun PartOnScreenAction() {
    LocalPartOnScreen.current?.let { MoreAction(homeScreenItems(it)) }
}

@Composable
internal fun homeScreenItems(part: TotumPart): List<MoreItem> {
    val context: Context = LocalContext.current
    val shortcuts = remember(context) { HomeScreenShortcuts(context) }
    val telling = rememberTelling()
    val noIcons = stringResource(R.string.part_home_not)
    fun put(locked: Boolean) {
        if (!shortcuts.requestPin(context.doorOf(part, locked))) telling.failed(noIcons, PartDoors.TAG)
    }
    return listOfNotNull(
        MoreItem(stringResource(R.string.part_home), Icons.Outlined.AddToHomeScreen, partHomeTag(part)) { put(false) },
        MoreItem(stringResource(R.string.part_home_locked), Icons.Outlined.Lock, PART_HOME_LOCKED_TAG) { put(true) }
            .takeIf { part == TotumPart.KIDS_CORNER },
    )
}

internal fun partHomeTag(part: TotumPart): String = "part-home-${part.key}"

const val PART_HOME_LOCKED_TAG: String = "part-home-locked"
