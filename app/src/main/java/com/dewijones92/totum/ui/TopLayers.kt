package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.busy.BusyBar
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.kidlock.KidLockedStage
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.ui.kids.KidsCornerStage
import com.dewijones92.totum.ui.player.SleepFarewellHost

@Composable
internal fun TopLayers(
    container: AppContainer,
    still: Boolean,
    onLock: () -> Unit,
    onSleepSettled: () -> Unit = {},
) {
    BusyBar(still = still, modifier = Modifier.safeDrawingPadding())
    SleepFarewellHost(container, onTimedOut = onSleepSettled)
    val locked by container.kidLock.locked.collectAsStateWithLifecycle()
    LaunchedEffect(locked) { if (locked) onLock() }
    val over by container.kidLock.over.collectAsStateWithLifecycle()
    if (locked) {
        when (over) {
            LockedOver.VIDEO -> KidLockedStage(container.playbackController, container.kidLock)
            LockedOver.GAMES -> KidsCornerStage(container.kidsCorner, container.kidLock)
        }
    }
}
