package com.dewijones92.totum.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.reminders.kit.HoldScreen
import com.dewijones92.totum.theme.Lemon90
import com.dewijones92.totum.theme.Sand5
import com.dewijones92.totum.theme.Sand85
import com.dewijones92.totum.theme.Sand99

@Composable
internal fun SleepFarewellHost(container: AppContainer, onTimedOut: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val latestTimedOut by rememberUpdatedState(onTimedOut)
    val farewell = remember(container, lifecycle, scope) {
        SleepFarewell(
            finished = container.sleepTimer.finished,
            playback = container.playbackController.state,
            kidLocked = container.kidLock.locked,
            inForeground = { lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) },
            scope = scope,
            onTimedOut = { latestTimedOut() },
        )
    }
    DisposableEffect(farewell) {
        val job = farewell.start()
        onDispose { job.cancel() }
    }
    val state by farewell.state.collectAsStateWithLifecycle()
    SleepFarewellOverlay(
        visible = state is SleepFarewellState.Showing,
        onDismiss = { farewell.dismiss("tapped") },
    )
}

@Composable
internal fun SleepFarewellOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (visible) {
        HoldScreen(
            keepOn = false,
            tag = "sleep",
            entered = "dewidebug sleep farewell releasing keepScreenOn so Android can turn the screen off",
        )
        BackHandler(onBack = onDismiss)
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(FADE_IN_MS)),
        exit = fadeOut(animationSpec = tween(FADE_OUT_MS)),
        modifier = modifier,
    ) {
        val interaction = remember { MutableInteractionSource() }
        Surface(
            color = Sand5,
            contentColor = Sand99,
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClickLabel = stringResource(R.string.sleep_farewell_dismiss_description),
                    onClick = onDismiss,
                )
                .testTag(SLEEP_FAREWELL_TAG),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(32.dp),
            ) {
                Text(
                    text = "🌙",
                    style = MaterialTheme.typography.displayLarge,
                    modifier = Modifier.clearAndSetSemantics {},
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.sleep_farewell_title),
                    style = MaterialTheme.typography.displayMedium,
                    color = Sand99,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.sleep_farewell_goodbye),
                    style = MaterialTheme.typography.headlineSmall,
                    color = Lemon90,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    text = stringResource(R.string.sleep_farewell_detail),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Sand85,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

const val SLEEP_FAREWELL_TAG = "sleep-farewell-overlay"

private const val FADE_IN_MS = 600
private const val FADE_OUT_MS = 500
