package com.dewijones92.totum.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.ai.DigestRuns
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.digest.DigestChapter
import com.dewijones92.totum.data.digest.DigestFit
import com.dewijones92.totum.data.digest.DigestSubject
import com.dewijones92.totum.data.digest.TranscriptDigest
import com.dewijones92.totum.data.digest.TranscriptText
import com.dewijones92.totum.data.digest.checkAgainst
import com.dewijones92.totum.data.transcript.Cue
import com.dewijones92.totum.playback.PlaybackState

internal const val DIGEST_SUMMARISE_TAG = "digestSummarise"
internal const val DIGEST_AGAIN_TAG = "digestAgain"
internal const val DIGEST_CARD_TAG = "digestCard"
internal const val DIGEST_CHAPTER_TAG = "digestChapter"
internal const val DIGEST_ASK_TAG = "digestAsk"
internal const val DIGEST_MOMENT_TAG = "digestMoment"
internal const val LONG_ITEM_SECONDS = 600

@Composable
internal fun TranscriptDigestPanel(
    state: PlaybackState,
    cues: List<Cue>,
    positionMs: Long,
    onSeekTo: (SeekAsk) -> Unit,
) {
    val runs = LocalDigests.current ?: return
    val seconds = ((state.durationMs ?: cues.lastOrNull()?.endMs ?: 0L) / MS).toInt()
    val subject = remember(state.itemId, state.title, seconds) {
        DigestSubject(state.itemId.value, state.title, state.artist.orEmpty(), seconds)
    }
    val kept by runs.kept.collectAsStateWithLifecycle()
    val summaries by runs.summaries.collectAsStateWithLifecycle()
    val asked by runs.asked.collectAsStateWithLifecycle()
    val held = kept[subject.itemId]
    val check = remember(held, cues) { held?.checkAgainst(cues) }
    if (held != null && check != null) {
        LaunchedEffect(subject.itemId, check) {
            Diag.log("digest", "dewidebug ${subject.itemId}: summary shown [${check.said} fromHome=${held.fromHome}]")
        }
    }
    val summary = summaries[subject.itemId]
    val summarising = stringResource(R.string.digest_op_summarise, state.title)
    val asking = stringResource(R.string.digest_op_ask, state.title)
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        if (held != null) {
            val otherVersion = check?.fit == DigestFit.ANOTHER_VERSION
            DigestCard(held.digest, otherVersion, summary, positionMs, onSeekTo) {
                runs.startSummary(subject, cues, summarising, again = true)
            }
        } else if (seconds >= LONG_ITEM_SECONDS) {
            SummariseButton(summary) { runs.startSummary(subject, cues, summarising, again = false) }
        }
        AskBox(asked[subject.itemId].orEmpty(), onSeekTo) { question ->
            runs.startAsking(subject, cues, question, asking)
        }
    }
}

@Composable
private fun SummariseButton(summary: DigestRuns.Summary?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val working = summary == DigestRuns.Summary.Working
        Button(onClick = onClick, enabled = !working, modifier = Modifier.testTag(DIGEST_SUMMARISE_TAG)) {
            Text(stringResource(if (working) R.string.digest_working else R.string.digest_summarise))
        }
        if (summary == null) {
            Text(
                stringResource(R.string.digest_summarise_hint),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SummaryFailure(summary)
    }
}

@Composable
private fun SummaryFailure(summary: DigestRuns.Summary?) {
    if (summary !is DigestRuns.Summary.Failed) return
    Text(
        stringResource(R.string.digest_failed, summary.why.removePrefix(FAILED)),
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun DigestCard(
    digest: TranscriptDigest,
    otherVersion: Boolean,
    summary: DigestRuns.Summary?,
    positionMs: Long,
    onSeekTo: (SeekAsk) -> Unit,
    onAgain: () -> Unit,
) {
    val playing = digest.chapters.indexOfLast { it.startSec * MS <= positionMs }
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag(DIGEST_CARD_TAG),
    ) {
        Text(stringResource(R.string.digest_title), style = MaterialTheme.typography.titleSmall)
        digest.tldr.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
        if (digest.chapters.isNotEmpty()) {
            Text(stringResource(R.string.digest_chapters), style = MaterialTheme.typography.titleSmall)
            digest.chapters.forEachIndexed { index, chapter ->
                ChapterRow(chapter, index == playing, onSeekTo)
            }
        }
        Text(
            stringResource(R.string.digest_ai_note),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (otherVersion) {
            Text(stringResource(R.string.digest_other_version), style = MaterialTheme.typography.bodyMedium)
        }
        val working = summary == DigestRuns.Summary.Working
        TextButton(onClick = onAgain, enabled = !working, modifier = Modifier.testTag(DIGEST_AGAIN_TAG)) {
            Text(stringResource(if (working) R.string.digest_working else R.string.digest_again))
        }
        SummaryFailure(summary)
    }
}

@Composable
private fun ChapterRow(chapter: DigestChapter, playing: Boolean, onSeekTo: (SeekAsk) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                val detail = "chapter tapped: \"${chapter.title}\" at ${chapter.startSec}s"
                onSeekTo(SeekAsk(SeekSource.DIGEST_CHAPTER, chapter.startSec * MS, detail))
            }
            .padding(vertical = 4.dp)
            .testTag(DIGEST_CHAPTER_TAG),
    ) {
        Text(
            TranscriptText.stamp(chapter.startSec),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            chapter.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (playing) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun AskBox(asked: List<DigestRuns.Asked>, onSeekTo: (SeekAsk) -> Unit, onAsk: (String) -> Unit) {
    var question by remember { mutableStateOf("") }
    val send = {
        val text = question.trim()
        if (text.isNotEmpty()) {
            onAsk(text)
            question = ""
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = question,
                onValueChange = { question = it },
                label = { Text(stringResource(R.string.digest_ask_label)) },
                placeholder = { Text(stringResource(R.string.digest_ask_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier.weight(1f).testTag(DIGEST_ASK_TAG),
            )
            TextButton(onClick = send, enabled = question.isNotBlank()) {
                Text(stringResource(R.string.digest_ask_send))
            }
        }
        asked.asReversed().forEach { AskedRow(it, onSeekTo) }
    }
}

@Composable
private fun AskedRow(asked: DigestRuns.Asked, onSeekTo: (SeekAsk) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        Text(stringResource(R.string.digest_question, asked.question), fontWeight = FontWeight.SemiBold)
        when (val phase = asked.answer) {
            DigestRuns.Answer.Stopped -> Text(stringResource(R.string.digest_ask_stopped))
            DigestRuns.Answer.Working -> Text(stringResource(R.string.digest_ask_working))
            is DigestRuns.Answer.Failed -> Text(
                stringResource(R.string.digest_ask_failed, phase.why.removePrefix(FAILED)),
                color = MaterialTheme.colorScheme.error,
            )
            is DigestRuns.Answer.Given -> {
                val answer = phase.answer
                Text(
                    if (answer.found) answer.answer else stringResource(R.string.digest_ask_not_found, answer.answer),
                    style = MaterialTheme.typography.bodyMedium,
                )
                answer.moments.forEach { moment ->
                    Text(
                        stringResource(R.string.digest_moment, TranscriptText.stamp(moment.atSec), moment.quote),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable {
                                val detail = "answer moment tapped: ${moment.atSec}s \"${moment.quote}\""
                                onSeekTo(SeekAsk(SeekSource.ASK_MOMENT, moment.atSec * MS, detail))
                            }
                            .padding(vertical = 4.dp)
                            .testTag(DIGEST_MOMENT_TAG),
                    )
                }
                if (answer.found && answer.moments.isEmpty()) {
                    Text(stringResource(R.string.digest_ask_no_moment), style = MaterialTheme.typography.labelMedium)
                }
                if (phase.shortened) {
                    Text(
                        stringResource(R.string.digest_ask_shortened),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private const val MS = 1000L
private const val FAILED = "❌ "
