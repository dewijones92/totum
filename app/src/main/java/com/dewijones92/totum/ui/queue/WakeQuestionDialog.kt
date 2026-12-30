package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.targets.wake.OffQuestion
import com.dewijones92.totum.targets.wake.WakeAnswer
import com.dewijones92.totum.targets.wake.WakeQuestion
import com.dewijones92.totum.targets.wake.WakeReason

/** The questions about a device's power, above every page. While this is not on screen, nobody can be asked. */
@Composable
internal fun PowerQuestions(targets: TargetsRepository) {
    val wake by targets.wakes.gate.question.collectAsStateWithLifecycle()
    wake?.let { asked -> WakeQuestionDialog(asked) { targets.wakes.gate.answer(asked, it) } }
    val off by targets.offQuestion.collectAsStateWithLifecycle()
    off?.let { asked -> OffQuestionDialog(asked) { yes -> targets.answerOff(asked, yes) } }
}

@Composable
internal fun WakeQuestionDialog(question: WakeQuestion, onAnswer: (WakeAnswer) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(WakeAnswer.CANCEL) },
        modifier = Modifier.testTag(WAKE_QUESTION_TAG),
        title = { Text(stringResource(R.string.wake_question_title, question.device)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val away = question.atHome == false
                Text(stringResource(if (away) R.string.wake_question_away else R.string.wake_question_not_known))
                (question.reason as? WakeReason.Plays)?.let { Text(it.words()) }
                FilledTonalButton(
                    onClick = { onAnswer(WakeAnswer.WAKE) },
                    modifier = Modifier.fillMaxWidth().testTag(WAKE_YES_TAG),
                ) { Text(stringResource(R.string.wake_yes)) }
                OutlinedButton(
                    onClick = { onAnswer(WakeAnswer.ONLY_OPEN) },
                    modifier = Modifier.fillMaxWidth().testTag(WAKE_ONLY_OPEN_TAG),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurfaceVariant),
                ) { Text(stringResource(R.string.wake_only_open)) }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { onAnswer(WakeAnswer.CANCEL) }) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun WakeReason.Plays.words(): String = title?.let { stringResource(R.string.wake_question_plays, it) }
    ?: stringResource(R.string.wake_question_plays_queue)

@Composable
private fun OffQuestionDialog(question: OffQuestion, onAnswer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        modifier = Modifier.testTag(OFF_QUESTION_TAG),
        title = { Text(stringResource(R.string.off_question_title, question.label)) },
        text = {
            Text(
                stringResource(R.string.off_question_plays, question.playing),
                Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = { onAnswer(true) }, modifier = Modifier.testTag(OFF_YES_TAG)) {
                Text(stringResource(R.string.off_question_yes))
            }
        },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.cancel)) } },
    )
}

const val WAKE_QUESTION_TAG = "wake-question"
const val WAKE_YES_TAG = "wake-yes"
const val WAKE_ONLY_OPEN_TAG = "wake-only-open"
const val OFF_QUESTION_TAG = "off-question"
const val OFF_YES_TAG = "off-yes"
