package com.dewijones92.totum.ui.kids

import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Clips
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Word
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.ownvoice.OwnVoice
import com.dewijones92.totum.ownvoice.OwnVoiceStep
import com.dewijones92.totum.ownvoice.WhyStopped
import com.dewijones92.totum.ui.common.rememberAskOrOpenSettings

internal class Recorder(
    val corner: KidsCorner,
    val voice: OwnVoice,
    val step: OwnVoiceStep,
    val kept: Set<Clip>,
    val record: (Clip) -> Unit,
) {
    val busy: Boolean get() = step is OwnVoiceStep.Recording
}

@Composable
internal fun rememberRecorder(corner: KidsCorner, voice: OwnVoice): Recorder {
    val step by voice.step.collectAsStateWithLifecycle()
    val kept by voice.kept.collectAsStateWithLifecycle()
    var wanted by remember { mutableStateOf<Clip?>(null) }
    val ask = rememberAskOrOpenSettings(Manifest.permission.RECORD_AUDIO) { wanted?.let(voice::record) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { voice.outOfSight() }
    DisposableEffect(Unit) {
        voice.leave()
        onDispose {
            voice.leave()
            corner.voice.stop()
        }
    }
    return Recorder(corner, voice, step, kept) { clip ->
        wanted = clip
        if (voice.mayListen) voice.record(clip) else ask()
    }
}

@Composable
internal fun CheckHeader(checking: Language, onCheck: (Language) -> Unit) {
    Column {
        Heading(R.string.kids_check)
        Note(stringResource(R.string.kids_check_detail))
        Note(stringResource(R.string.kids_own_detail))
        if (checking == Language.MANDARIN) Note(stringResource(R.string.kids_check_family))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Language.entries.forEach { language ->
                FilterChip(
                    selected = language == checking,
                    onClick = { onCheck(language) },
                    label = { Text(language.ownName) },
                    modifier = Modifier.testTag("$KIDS_CHECK_TAG${language.code}"),
                )
            }
        }
    }
}

@Composable
internal fun WordVoice(word: Word, language: Language, settings: KidsSettings, recorder: Recorder) {
    val clip = Clip(word.id, language)
    val said = listOfNotNull(word.written.getValue(language), word.pinyin.takeIf { language == Language.MANDARIN })
        .joinToString(" ")
    val waiting = (recorder.step as? OwnVoiceStep.Waiting)?.clip == clip
    val largeLetters = LocalDensity.current.fontScale >= BUTTON_BELOW_FROM
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { recorder.corner.hear(clip) },
                enabled = !recorder.busy && (waiting || clip in recorder.kept || clip in Clips.all),
            ) { Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.kids_play, said)) }
            Column(Modifier.weight(1f)) {
                val english = word.written.getValue(Language.ENGLISH)
                Text(
                    text = if (language == Language.ENGLISH) said else "$said · $english",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = whoseVoice(clip, recorder),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!waiting) RecordButton(clip, said, recorder)
            if (!largeLetters) AwayWithIt(clip, settings, recorder)
        }
        if (largeLetters) AwayWithIt(clip, settings, recorder, Modifier.align(Alignment.End))
        if (waiting) KeepIt(clip, recorder)
        messageFor(clip, recorder.step)?.let { Note(it) }
    }
}

@Composable
private fun whoseVoice(clip: Clip, recorder: Recorder): String = when {
    recorder.step == OwnVoiceStep.Recording(clip) -> stringResource(R.string.kids_own_recording)
    (recorder.step as? OwnVoiceStep.Waiting)?.clip == clip -> stringResource(R.string.kids_own_waiting)
    clip in recorder.kept -> stringResource(R.string.kids_own_kept)
    clip in Clips.all -> stringResource(R.string.kids_voice_by, Clips.creditFor(clip).author)
    else -> stringResource(R.string.kids_own_none_yet)
}

@Composable
private fun RecordButton(clip: Clip, said: String, recorder: Recorder) {
    val tagged = Modifier.testTag("$KIDS_RECORD_TAG${clip.key}")
    if (recorder.step == OwnVoiceStep.Recording(clip)) {
        FilledIconButton(
            onClick = recorder.voice::finish,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
            modifier = tagged,
        ) { Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.kids_own_stop, said)) }
    } else {
        IconButton(onClick = { recorder.record(clip) }, enabled = !recorder.busy, modifier = tagged) {
            Icon(Icons.Filled.Mic, contentDescription = stringResource(R.string.kids_own_record, said))
        }
    }
}

@Composable
private fun AwayWithIt(clip: Clip, settings: KidsSettings, recorder: Recorder, modifier: Modifier = Modifier) {
    val out = settings.leavesOut(clip)
    when (clip) {
        in recorder.kept -> TextButton(
            onClick = { recorder.voice.delete(clip) },
            enabled = !recorder.busy,
            modifier = modifier.testTag("$KIDS_DELETE_OWN_TAG${clip.key}"),
        ) { Text(stringResource(R.string.kids_own_delete)) }
        in Clips.all -> TextButton(
            onClick = { recorder.corner.change("${clip.key} left out=${!out}") { it.leavingOut(clip, !out) } },
            modifier = modifier.testTag("$KIDS_LEAVE_OUT_TAG${clip.key}"),
        ) { Text(stringResource(if (out) R.string.kids_put_back else R.string.kids_leave_out)) }
        else -> Unit
    }
}

@Composable
private fun KeepIt(clip: Clip, recorder: Recorder) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.padding(horizontal = 8.dp),
) {
    Button(onClick = recorder.voice::keep, modifier = Modifier.testTag(KIDS_KEEP_TAG)) {
        Text(stringResource(R.string.kids_own_keep))
    }
    OutlinedButton(onClick = { recorder.record(clip) }, modifier = Modifier.testTag(KIDS_AGAIN_OWN_TAG)) {
        Text(stringResource(R.string.kids_own_again))
    }
    TextButton(onClick = recorder.voice::drop, modifier = Modifier.testTag(KIDS_DROP_TAG)) {
        Text(stringResource(R.string.kids_own_drop))
    }
}

@Composable
private fun messageFor(clip: Clip, step: OwnVoiceStep): String? = when (step) {
    is OwnVoiceStep.Stopped -> stringResource(step.why.said).takeIf { step.clip == clip }
    is OwnVoiceStep.Waiting ->
        stringResource(
            R.string.kids_own_first_the_other,
            Words[step.clip.word].written.getValue(step.clip.language),
            step.clip.language.ownName,
        ).takeIf { step.alsoAskedFor == clip }
    OwnVoiceStep.Idle, is OwnVoiceStep.Recording -> null
}

private val WhyStopped.said: Int
    get() = when (this) {
        WhyStopped.NOT_ALLOWED -> R.string.kids_own_not_allowed
        WhyStopped.NO_MICROPHONE -> R.string.kids_own_no_microphone
        WhyStopped.NOTHING_HEARD -> R.string.kids_own_nothing_heard
        WhyStopped.SOUND_TAKEN -> R.string.kids_own_sound_taken
        WhyStopped.ALARM -> R.string.kids_own_alarm
        WhyStopped.LOCKED -> R.string.kids_own_locked
        WhyStopped.LEFT -> R.string.kids_own_left
        WhyStopped.NOT_SAVED -> R.string.kids_own_not_saved
    }

@Composable
internal fun DeleteAllRecordings(recorder: Recorder) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val count = recorder.kept.size
    if (count == 0) return
    TextButton(
        onClick = { asking = true },
        enabled = !recorder.busy,
        modifier = Modifier.padding(horizontal = 8.dp).testTag(KIDS_DELETE_ALL_TAG),
    ) { Text(stringResource(R.string.kids_own_delete_all)) }
    if (!asking) return
    AlertDialog(
        onDismissRequest = { asking = false },
        text = { Text(pluralStringResource(R.plurals.kids_own_delete_all_ask, count, count)) },
        confirmButton = {
            TextButton(
                onClick = {
                    asking = false
                    recorder.voice.deleteAll()
                },
                modifier = Modifier.testTag(KIDS_DELETE_ALL_YES_TAG),
            ) { Text(stringResource(R.string.kids_own_delete)) }
        },
        dismissButton = {
            TextButton(onClick = { asking = false }) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

internal const val KIDS_CHECK_TAG = "kids-check-"
internal const val KIDS_LEAVE_OUT_TAG = "kids-leave-out-"
internal const val KIDS_RECORD_TAG = "kids-record-"
internal const val KIDS_KEEP_TAG = "kids-keep"
internal const val KIDS_AGAIN_OWN_TAG = "kids-record-again"
internal const val KIDS_DROP_TAG = "kids-drop"
internal const val KIDS_DELETE_OWN_TAG = "kids-delete-own-"
internal const val KIDS_DELETE_ALL_TAG = "kids-delete-all"
internal const val KIDS_DELETE_ALL_YES_TAG = "kids-delete-all-yes"
private const val BUTTON_BELOW_FROM = 1.5f
