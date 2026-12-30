package com.dewijones92.totum.ui.cast

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.cast.LetTvInQuestion
import com.dewijones92.totum.cast.NearbyDeviceController
import com.dewijones92.totum.cast.TvFromHome
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PlaysFrom
import com.dewijones92.totum.targets.SoundOnlyQuestion

/** Asked right after the PIN, and from the button in the row of the TV (ADR 332). */
@Composable
internal fun LetTvInDialog(fromHome: TvFromHome) {
    val question by fromHome.question.collectAsStateWithLifecycle()
    question?.let { LetTvInDialog(it, fromHome::answer) }
}

@Composable
internal fun LetTvInDialog(question: LetTvInQuestion, onAnswer: (yes: Boolean) -> Unit) = AlertDialog(
    onDismissRequest = { onAnswer(false) },
    modifier = Modifier.testTag(LET_TV_IN_DIALOG_TAG),
    title = { Text(stringResource(R.string.let_tv_in_title, question.device.name)) },
    text = {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.let_tv_in_means))
            Text(question.endsAtMs?.let { howLongAVisitLasts(it) } ?: stringResource(R.string.let_tv_in_mine))
        }
    },
    confirmButton = {
        TextButton(onClick = { onAnswer(true) }, modifier = Modifier.testTag(LET_TV_IN_YES_TAG)) {
            Text(stringResource(R.string.let_tv_in_yes))
        }
    },
    dismissButton = {
        TextButton(onClick = { onAnswer(false) }, modifier = Modifier.testTag(LET_TV_IN_LATER_TAG)) {
            Text(stringResource(R.string.whose_tv_later))
        }
    },
)

@Composable
private fun howLongAVisitLasts(untilMs: Long): String {
    val whole = DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME
    return stringResource(
        R.string.let_tv_in_visit,
        DateUtils.formatDateTime(LocalContext.current, untilMs, whole),
    )
}

/** Before a film goes to a TV that gets only its sound from home. */
@Composable
internal fun SoundOnlyDialog(question: SoundOnlyQuestion, nearby: NearbyDeviceController) {
    LifecycleStartEffect(question) {
        question.isSeen = true
        onStopOrDispose { question.isSeen = false }
    }
    val ask by question.ask.collectAsStateWithLifecycle()
    val now = ask ?: return
    val devices by nearby.devices.collectAsStateWithLifecycle()
    val here = devices.flatMap { it.allOptions }.firstOrNull {
        it.protocol == DiscoveredProtocol.TOTUM_TV && it.deviceId == now.target.id && !it.remembered
    }
    SoundOnlyDialog(
        tv = now.target.label,
        onSound = { question.answer(now, soundIsEnough = true) },
        onLeave = { question.answer(now, soundIsEnough = false) },
        onFromThisPhone = here?.let { device ->
            {
                question.answer(now, soundIsEnough = false)
                nearby.tvNotes.went(now.target.id, PlaysFrom.THIS_PHONE)
                nearby.connect(device, now.start, now.run)
            }
        },
    )
}

@Composable
internal fun SoundOnlyDialog(tv: String, onSound: () -> Unit, onLeave: () -> Unit, onFromThisPhone: (() -> Unit)?) =
    AlertDialog(
        onDismissRequest = onLeave,
        modifier = Modifier.testTag(SOUND_ONLY_DIALOG_TAG),
        title = { Text(stringResource(R.string.sound_only_title)) },
        text = {
            val how = if (onFromThisPhone != null) R.string.sound_only_or_phone else R.string.sound_only_not_near
            Text(stringResource(how, tv), Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            Column {
                onFromThisPhone?.let {
                    TextButton(onClick = it, modifier = Modifier.testTag(SOUND_ONLY_PHONE_TAG)) {
                        Text(stringResource(R.string.sound_only_from_phone))
                    }
                }
                TextButton(onClick = onSound, modifier = Modifier.testTag(SOUND_ONLY_YES_TAG)) {
                    Text(stringResource(R.string.sound_only_yes))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onLeave, modifier = Modifier.testTag(SOUND_ONLY_LEAVE_TAG)) {
                Text(stringResource(R.string.sound_only_leave))
            }
        },
    )

const val LET_TV_IN_DIALOG_TAG: String = "let-tv-in-dialog"
const val LET_TV_IN_YES_TAG: String = "let-tv-in-yes"
const val LET_TV_IN_LATER_TAG: String = "let-tv-in-later"
const val SOUND_ONLY_DIALOG_TAG: String = "sound-only-dialog"
const val SOUND_ONLY_YES_TAG: String = "sound-only-yes"
const val SOUND_ONLY_PHONE_TAG: String = "sound-only-from-this-phone"
const val SOUND_ONLY_LEAVE_TAG: String = "sound-only-leave"
