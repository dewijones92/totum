package com.dewijones92.totum.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

/**
 * System back for a page that the shell can cover with the player, the Shorts reel or a page of its own.
 *
 * Android asks the handler that was registered last. The tabs are laid out after what covers them, so each time the
 * whole shell is drawn anew (after picture-in-picture, or when Android restores the app) a hidden page would be asked
 * first and would close unseen. A covered page therefore does not answer at all.
 */
@Composable
internal fun PageBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    BackHandler(enabled = enabled && !LocalAnimationsHidden.current, onBack = onBack)
}
