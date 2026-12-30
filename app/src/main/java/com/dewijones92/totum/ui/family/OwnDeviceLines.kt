package com.dewijones92.totum.ui.family

import android.text.format.DateUtils
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.targets.TargetsRepository
import kotlinx.coroutines.delay

/** What is different about a device that somebody else holds: asleep, in a game, or playing on something else. */
@Composable
internal fun OwnDeviceLines(targets: TargetsRepository, state: TargetState) {
    if (state.power == TargetPower.ASLEEP) Text(asleepWords(state.heardAgoMs), Modifier.testTag(ASLEEP_TAG))
    if (state.gameOpen && state.through == null) Text(stringResource(R.string.family_game_open))
    state.through?.let { Text(stringResource(R.string.family_plays_through, it)) }
    val offered by targets.options.collectAsStateWithLifecycle()
    val other = offered.firstOrNull { it.id == state.sendsTo && !it.isPhone } ?: return
    Text(stringResource(R.string.family_sends_to, other.target.label))
    TextButton(onClick = { targets.select(other.id) }) { Text(stringResource(R.string.family_open_sends_to)) }
}

@Composable
private fun asleepWords(heardAgoMs: Long?): String {
    val ago = heardAgoMs ?: return stringResource(R.string.family_asleep)
    val now = System.currentTimeMillis()
    val seen = DateUtils.getRelativeTimeSpanString(now - ago, now, DateUtils.MINUTE_IN_MILLIS)
    return stringResource(R.string.family_asleep_seen, seen.toString())
}

/** For as long as this is on the screen, plays keep going to that device (ADR 344). */
@Composable
internal fun StaysChosenWhileShown(targets: TargetsRepository, id: String) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(targets, id, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                targets.lookedAt(id)
                delay(LOOKS_EVERY_MS)
            }
        }
    }
}

/** On the controlled device, all the time: [phone] can change what plays there. */
@Composable
internal fun WhoControlsThis(phone: String, padStatusBar: Boolean) = Text(
    stringResource(R.string.family_here_controller, phone),
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier
        .then(if (padStatusBar) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier)
        .padding(horizontal = 12.dp, vertical = 2.dp)
        .testTag(WHO_CONTROLS_TAG),
)

internal const val ASLEEP_TAG = "family-asleep"
internal const val WHO_CONTROLS_TAG = "family-who-controls"
private const val LOOKS_EVERY_MS = 60_000L
