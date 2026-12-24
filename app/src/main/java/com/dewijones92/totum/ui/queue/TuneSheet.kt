package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.music.RadioTuning
import com.dewijones92.totum.ui.common.RadioVarietyDial
import kotlinx.coroutines.launch

internal const val QUEUE_GROUP_TUNE_TAG = "queue-group-tune"
internal const val TUNE_SHEET_TAG = "radio-tune-sheet"
internal const val TUNE_ANY_MOOD_TAG = "radio-tune-any-mood"
internal const val TUNE_APPLY_TAG = "radio-tune-apply"

internal fun tuneMoodTag(mood: String): String = "radio-tune-mood-$mood"

@Composable
internal fun rememberTuneAsk(container: AppContainer): (() -> Unit)? {
    val tuning by container.musicRadio.tuning.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    val live = tuning ?: return null
    if (open) {
        TuneSheet(live, container.musicRadio.dial, onDismiss = { open = false }) { variety, mood ->
            open = false
            container.appPreferences.setRadioVariety(variety)
            container.applicationScope.launch { container.musicRadio.retune(mood) }
        }
    }
    return { open = true }
}

@Composable
internal fun TuneButtonUnder(
    title: String,
    onTune: (() -> Unit)?,
    modifier: Modifier,
    heading: @Composable () -> Unit,
) {
    Column(modifier) {
        heading()
        onTune?.let { TuneButton(title, it) }
    }
}

@Composable
private fun TuneButton(title: String, onClick: () -> Unit) {
    val spoken = stringResource(R.string.radio_tune_spoken, title)
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.testTag(QUEUE_GROUP_TUNE_TAG).semantics { contentDescription = spoken },
    ) {
        Text(stringResource(R.string.radio_tune))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TuneSheet(
    tuning: RadioTuning,
    variety: RadioVariety,
    onDismiss: () -> Unit,
    onApply: (RadioVariety, String?) -> Unit,
) {
    var chosen by remember(tuning.groupId) { mutableStateOf(variety) }
    var mood by remember(tuning.groupId) { mutableStateOf(tuning.mood) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp).testTag(TUNE_SHEET_TAG),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            ) {
                Text(
                    stringResource(R.string.radio_tune_title, tuning.title),
                    style = MaterialTheme.typography.titleMedium,
                )
                RadioVarietyDial(chosen, onChoose = { chosen = it })
                if (tuning.moods.isNotEmpty()) MoodChips(tuning.moods, mood) { mood = it }
                Text(
                    stringResource(R.string.radio_tune_explained),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = { onApply(chosen, mood) },
                modifier = Modifier.fillMaxWidth().testTag(TUNE_APPLY_TAG),
            ) {
                Text(stringResource(R.string.radio_tune_apply))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoodChips(moods: List<String>, chosen: String?, onChoose: (String?) -> Unit) {
    Column {
        Text(stringResource(R.string.radio_mood_title), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = chosen == null,
                onClick = { onChoose(null) },
                label = { Text(stringResource(R.string.radio_mood_any)) },
                modifier = Modifier.testTag(TUNE_ANY_MOOD_TAG),
            )
            moods.forEach { mood ->
                FilterChip(
                    selected = mood == chosen,
                    onClick = { onChoose(mood) },
                    label = { Text(mood) },
                    modifier = Modifier.testTag(tuneMoodTag(mood)),
                )
            }
        }
    }
}
