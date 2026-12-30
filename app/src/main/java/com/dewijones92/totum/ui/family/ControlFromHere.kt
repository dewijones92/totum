package com.dewijones92.totum.ui.family

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.data.family.FamilyId
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.family.FamilyControl
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvRefusal
import com.dewijones92.totum.ui.common.PinField
import com.dewijones92.totum.ui.devices.Line
import com.dewijones92.totum.ui.devices.SectionTitle
import kotlinx.coroutines.launch

/** On the page of another device: whether this phone controls it, and the way to begin and to end that (ADR 344). */
@Composable
internal fun ControlFromHere(container: AppContainer, device: FamilyId, signIn: String, title: String) {
    val family = container.family
    val devices by family.devices.agreed.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    val refused by produceState(false, device.id, devices) {
        if (devices.any { it.id == device.id }) family.phone.look()
        value = family.phone.isRefusedBy(device.id)
    }
    val space = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    SectionTitle(stringResource(R.string.family_there_title))
    when {
        devices.any { it.id == device.id } -> {
            if (refused) {
                Line(stringResource(R.string.family_there_no_more), Modifier.testTag(REFUSED_TAG))
                AskButton(space) { asking = true }
            } else {
                Line(stringResource(R.string.family_there_yes), Modifier.testTag(CONTROLLED_TAG))
            }
            OutlinedButton(
                onClick = { container.applicationScope.launch { family.phone.end(device.id) } },
                modifier = space.testTag(STOP_CONTROLLING_TAG),
            ) { Text(stringResource(R.string.family_there_stop)) }
        }
        device.id.isBlank() -> Line(stringResource(R.string.family_there_no_id))
        else -> AskButton(space) { asking = true }
    }
    if (asking) AskDialog(family, device, signIn, title) { asking = false }
}

@Composable
private fun AskButton(modifier: Modifier, onAsk: () -> Unit) =
    Button(onClick = onAsk, modifier = modifier.testTag(START_CONTROLLING_TAG)) {
        Text(stringResource(R.string.family_there_start))
    }

@Composable
private fun AskDialog(
    family: FamilyControl,
    device: FamilyId,
    signIn: String,
    title: String,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf<TvCalls.PinAsked?>(null) }
    var no by remember { mutableStateOf<TvAnswer<*>?>(null) }
    var pin by remember { mutableStateOf("") }
    val go: () -> Unit = {
        val waiting = asked
        scope.launch {
            busy = true
            no = null
            if (waiting == null) {
                val answer = family.pairing.askToControl(device.id)
                asked = (answer as? TvAnswer.Yes)?.value
                no = answer.takeIf { it !is TvAnswer.Yes }
            } else {
                val tried = family.pairing.finish(waiting, device, signIn, pin)
                if (tried.answer is TvAnswer.Yes) onDone() else no = tried.answer
                asked = tried.again
                pin = ""
            }
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(title) },
        text = {
            Column {
                if (asked == null) {
                    Text(stringResource(R.string.family_there_how))
                } else {
                    PinField(
                        pin,
                        onPinChange = { pin = it },
                        onSubmit = { if (!busy && pin.isNotBlank()) go() },
                        stringResource(R.string.family_there_number),
                        Modifier.testTag(NUMBER_TAG),
                    )
                }
                if (busy) Text(stringResource(R.string.family_there_asking))
                no?.let { Text(whyNot(it), Modifier.testTag(WHY_NOT_TAG)) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = go,
                enabled = !busy && (asked == null || pin.isNotBlank()),
                modifier = Modifier.testTag(ASK_TAG),
            ) { Text(stringResource(if (asked == null) R.string.family_there_ask else R.string.family_there_agree)) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun whyNot(answer: TvAnswer<*>): String = when (answer) {
    is TvAnswer.Yes -> ""
    is TvAnswer.Silent -> stringResource(R.string.family_no_answer)
    is TvAnswer.No -> when (answer.why) {
        TvRefusal.WRONG_PIN -> stringResource(R.string.family_no_wrong_pin, answer.triesLeft)
        TvRefusal.WAIT -> pluralStringResource(R.plurals.family_too_many, answer.waitS, answer.waitS)
        TvRefusal.BUSY -> stringResource(R.string.family_no_busy)
        TvRefusal.TOO_LATE -> stringResource(R.string.family_no_too_late)
        TvRefusal.NOT_ON_SCREEN, TvRefusal.NOT_PAIRED -> stringResource(R.string.family_no_page)
        // The clock only matters to a visit, and nobody visits a device of their own.
        TvRefusal.NOT_UNDERSTOOD, TvRefusal.TV_TOO_OLD, TvRefusal.PHONE_TOO_OLD, TvRefusal.CLOCK_BEHIND ->
            stringResource(R.string.family_no_too_old)
    }
}

internal const val CONTROLLED_TAG = "family-controlled"
internal const val REFUSED_TAG = "family-refused"
internal const val START_CONTROLLING_TAG = "family-start-controlling"
internal const val STOP_CONTROLLING_TAG = "family-stop-controlling"
internal const val NUMBER_TAG = "family-number"
internal const val ASK_TAG = "family-ask"
internal const val WHY_NOT_TAG = "family-why-not"
