package com.dewijones92.totum.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The account-side actions of the full player, read live from the watch view model. */
@Composable
internal fun rememberWatchActions(viewModel: WatchViewModel): WatchActions {
    val signedIn by viewModel.signedIn.collectAsStateWithLifecycle()
    val rating by viewModel.rating.collectAsStateWithLifecycle()
    val watchLater by viewModel.watchLater.collectAsStateWithLifecycle()
    val postState by viewModel.postState.collectAsStateWithLifecycle()
    return WatchActions(
        canAct = signedIn,
        rating = rating,
        watchLater = watchLater,
        onWatchLaterSeen = viewModel::watchLaterSeen,
        onToggleLike = viewModel::toggleLike,
        onToggleDislike = viewModel::toggleDislike,
        onToggleWatchLater = viewModel::toggleWatchLater,
        postState = postState,
        onPostComment = viewModel::postComment,
        onPostHandled = viewModel::clearPostState,
    )
}
