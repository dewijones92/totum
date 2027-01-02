package com.dewijones92.totum.ui.family

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.family.ControlledHere
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.devices.Line
import com.dewijones92.totum.ui.settings.signedInToHome
import kotlinx.coroutines.launch

/** The page on the device that is to be controlled: the yes to it, the number, and the end of it (ADR 344). */
@Composable
internal fun ControlledHereScreen(container: AppContainer, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val here = container.family.here
    val settings by container.appPreferences.settings.collectAsStateWithLifecycle()
    val controller by here.controller.collectAsStateWithLifecycle()
    Surface(modifier.fillMaxSize()) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            BackHeader(stringResource(R.string.family_here_title), onBack, scrollsAway = false)
            Line(stringResource(R.string.family_here_what))
            Line(stringResource(R.string.family_here_what_not))
            Line(stringResource(R.string.family_here_when))
            controller?.let { name ->
                Line(stringResource(R.string.family_here_controller, name), Modifier.testTag(CONTROLLER_TAG))
                OutlinedButton(
                    onClick = { container.applicationScope.launch { here.end() } },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag(STOP_BEING_CONTROLLED_TAG),
                ) { Text(stringResource(R.string.family_here_stop)) }
            }
            if (settings.signedInToHome()) {
                LettingAPhoneAsk(here)
            } else {
                Line(stringResource(R.string.family_here_sign_in))
            }
        }
    }
}

@Composable
private fun LettingAPhoneAsk(here: ControlledHere) {
    val shown by here.shown.collectAsStateWithLifecycle()
    val asking by here.asking.collectAsStateWithLifecycle()
    DisposableEffect(here) { onDispose { here.letNobodyAsk() } }
    when (val now = shown) {
        null -> if (asking) Line(stringResource(R.string.family_here_waiting), Modifier.testTag(WAITING_TAG))
        is TvPairingShown.Pin -> {
            Line(stringResource(R.string.family_here_pin, now.phone))
            Text(
                now.pin,
                style = MaterialTheme.typography.displayMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag(PIN_TAG),
            )
        }
        is TvPairingShown.Paired -> Line(stringResource(R.string.family_here_paired, now.phone))
        is TvPairingShown.TooManyTries ->
            Line(pluralStringResource(R.plurals.family_too_many, now.waitS, now.waitS))
    }
    if (!asking) {
        Button(
            onClick = { here.letAPhoneAsk() },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag(LET_ASK_TAG),
        ) { Text(stringResource(R.string.family_here_let_ask)) }
    }
}

internal const val CONTROLLER_TAG = "family-controller"
internal const val STOP_BEING_CONTROLLED_TAG = "family-stop-being-controlled"
internal const val WAITING_TAG = "family-waiting"
internal const val PIN_TAG = "family-pin"
internal const val LET_ASK_TAG = "family-let-ask"
