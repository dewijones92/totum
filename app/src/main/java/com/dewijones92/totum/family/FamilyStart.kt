package com.dewijones92.totum.family

import com.dewijones92.totum.di.AppContainer
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Listens to the phone that controls this device, and lets go of whoever is signed out. */
internal fun startFamilyControl(container: AppContainer, screenShown: StateFlow<Boolean>) {
    val family = container.family
    val player = container.playbackController
    val queue = container.playbackQueue
    val plays = player.state.map { it?.isPlaying == true }.distinctUntilChanged()
    val playsOn = combine(player.playsOn, container.targets.selected) { through, sendsTo -> through to sendsTo }
    val around = combine(playsOn, container.kidLock.gameOpen, queue.starting) { on, game, starting ->
        Triple(on, game, starting)
    }
    family.here.start(
        active = combine(screenShown, plays) { shown, playing -> shown || playing },
        changes = combine(player.state, queue.state, around) { now, snapshot, more -> Triple(now, snapshot, more) },
    )
    container.applicationScope.launch {
        container.appPreferences.settings.map { it.homeServerToken }.distinctUntilChanged().drop(1)
            .filter { it.isBlank() }.collect { family.ends.thisOneSignedOut() }
    }
    container.applicationScope.launch {
        screenShown.filter { it }.collect { family.ends.look() }
    }
}
