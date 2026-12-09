package com.dewijones92.totum.ui.queue

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.DockPlayer
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.barDecision
import com.dewijones92.totum.data.targets.dockPlayerFor
import com.dewijones92.totum.targets.TargetsRepository

internal data class SelectedRemote(val state: TargetState, val colour: Color)

internal sealed interface DockShown {
    data class Remote(val remote: SelectedRemote) : DockShown

    data object Phone : DockShown
}

@Composable
internal fun rememberDockShown(targets: TargetsRepository): DockShown {
    if (!targets.available) return DockShown.Phone
    val listed by targets.targets.collectAsStateWithLifecycle()
    val selected by targets.selected.collectAsStateWithLifecycle()
    val colours by targets.colours.collectAsStateWithLifecycle()
    val player = listed.dockPlayerFor(selected)
    val why = listed.barDecision(selected).why
    val owner = when (player) {
        is DockPlayer.Remote -> "the one player, playing on ${player.state.target.label}"
        DockPlayer.Phone -> "the one player, playing on this phone"
    }
    LaunchedEffect(owner, selected) { Diag.log("targets", "dewidebug player destination is $owner: $why") }
    return when (player) {
        is DockPlayer.Remote ->
            DockShown.Remote(SelectedRemote(player.state, TargetColours.of(colours, player.state.target.id).asColour()))
        DockPlayer.Phone -> DockShown.Phone
    }
}
