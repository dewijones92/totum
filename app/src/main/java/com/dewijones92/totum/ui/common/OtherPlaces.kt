package com.dewijones92.totum.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.QUICK_PAUSE_MS
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.targets.BackToThePhonesPlace
import com.dewijones92.totum.targets.NotedPlace
import com.dewijones92.totum.targets.OtherPlace
import com.dewijones92.totum.targets.PlacesFromDevices
import com.dewijones92.totum.targets.deviceAt
import com.dewijones92.totum.targets.playGoesOnFrom
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

internal val LocalOtherPlaces = staticCompositionLocalOf<PlacesFromDevices?> { null }

internal val LocalReachedOnDevices =
    staticCompositionLocalOf<State<Map<String, NotedPlace>>> { mutableStateOf(emptyMap()) }

@Composable
internal fun rememberReachedOnDevices(places: PlacesFromDevices?): State<Map<String, NotedPlace>> =
    remember(places) { places?.reached ?: MutableStateFlow<Map<String, NotedPlace>>(emptyMap()) }
        .collectAsStateWithLifecycle()

@Composable
internal fun otherPlaceOf(id: MediaItemId): OtherPlace? {
    val places = LocalOtherPlaces.current ?: return null
    val others by places.others.collectAsStateWithLifecycle()
    return others[id.value]
}

@Composable
internal fun reachedInRow(id: MediaItemId): NotedPlace? {
    val reached = LocalReachedOnDevices.current
    val plays = LocalPlayStates.current
    return remember(reached, plays, id) {
        derivedStateOf {
            reached.value[id.value]?.takeIf { noted ->
                (plays.value[id] as? PlayState.InProgress)?.let { noted.deviceAt(it.positionMs) } != null
            }
        }
    }.value
}

@Composable
internal fun reachedInThePlayer(state: PlaybackState): NotedPlace? {
    if (LocalOtherPlaces.current == null) return null
    val reached = LocalReachedOnDevices.current
    val live = LocalLivePosition.current
    return remember(reached, live, state.itemId, state.positionMs) {
        derivedStateOf {
            val atMs = live?.value?.positionMs ?: state.positionMs
            reached.value[state.itemId.value]?.takeIf { it.deviceAt(atMs) != null }
        }
    }.value
}

@Composable
internal fun PlayGoesOnLine(state: PlaybackState, modifier: Modifier = Modifier) {
    val place = whatPlayGoesOnFrom(state) ?: return
    val device = place.device ?: return
    Text(
        text = stringResource(R.string.play_goes_on_from, formatClock(place.positionMs.milliseconds), device),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.testTag(PLAY_GOES_ON_TAG),
    )
}

@Composable
private fun whatPlayGoesOnFrom(state: PlaybackState): OtherPlace? {
    val places = LocalOtherPlaces.current
    val waiting = otherPlaceOf(state.itemId)?.takeIf { it.waits }
    if (places == null || waiting == null) return null
    if (state.wantsToPlay || state.hasEnded) return null
    val pausedAtMs = LocalLivePosition.current?.value?.positionMs ?: state.positionMs
    val id = state.itemId.value
    val place by produceState<OtherPlace?>(null, places, id, waiting, pausedAtMs) {
        value = places.playGoesOnFrom(id, pausedAtMs)
        if (value == null) {
            delay(QUICK_PAUSE_MS)
            value = places.playGoesOnFrom(id, pausedAtMs)
        }
    }
    return place
}

@Composable
internal fun rememberGoingBack(container: AppContainer): (QueueNotice.CarriedOn) -> Unit {
    val scope = rememberCoroutineScope()
    return remember(container, scope) {
        val back = container.targets.places?.let {
            BackToThePhonesPlace(it, container.playbackController, container.targets)
        }
        val go = { notice: QueueNotice.CarriedOn ->
            scope.launch { back?.go(notice) }
            Unit
        }
        go
    }
}

const val PLAY_GOES_ON_TAG = "play-goes-on"
