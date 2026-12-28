package com.dewijones92.totum.ui.cast

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.SoundOffer
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.needsALook
import com.dewijones92.totum.playback.cast.control.SoundChoice
import com.dewijones92.totum.ui.common.rememberCopier
import kotlinx.coroutines.delay

/** The closed card: one sentence. Where [onToggle] is null there is nothing to open here. */
@Composable
internal fun SendingSentence(words: String, open: Boolean, onToggle: (() -> Unit)?, modifier: Modifier = Modifier) {
    if (onToggle == null) {
        Text(words, style = MaterialTheme.typography.labelLarge, modifier = modifier.testTag(SENDING_SENTENCE_TAG))
        return
    }
    Opener(open, onToggle, R.string.sending_show, R.string.sending_hide, modifier.testTag(SENDING_SENTENCE_TAG)) {
        Text(words, style = MaterialTheme.typography.labelLarge, modifier = it)
    }
}

/** The card where nothing else stands beside its sentence. */
@Composable
internal fun SendingInFull(sending: Sending, paused: Boolean, modifier: Modifier = Modifier) {
    val words = rememberSendingWords()
    val card = LocalSendingCardOpen.current
    val open by card.open.collectAsStateWithLifecycle()
    Column(modifier) {
        SendingSentence(words.sentence(sending, paused), open, onToggle = { card.set(!open) })
        if (open) SendingDetails(sending, words, paused)
    }
}

/** Everything that is known about it, in words. */
@Composable
internal fun SendingDetails(
    sending: Sending,
    words: SendingWords,
    paused: Boolean,
    modifier: Modifier = Modifier,
    onSound: ((SoundChoice) -> Unit)? = null,
) {
    val parts = remember(sending, words) { words.parts(sending) }
    val copy = rememberCopier()
    val what = stringResource(R.string.sending_copied_what)
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxWidth().testTag(SENDING_DETAILS_TAG),
    ) {
        Steps(sending, words)
        parts.forEach { part ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                PartTitle(part.title)
                part.lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        val offer = sending.soundOffer
        if (offer != null && onSound != null) TheOtherSound(offer, onSound)
        TextButton(
            onClick = { copy(words.allOf(sending, System.currentTimeMillis(), paused), what) },
            modifier = Modifier.testTag(SENDING_COPY_TAG),
        ) {
            Text(stringResource(R.string.sending_copy))
        }
    }
}

/** The one choice about the sound of a film. It is remembered for the device. */
@Composable
private fun TheOtherSound(offer: SoundOffer, onSound: (SoundChoice) -> Unit) {
    val (label, what, choice) = when (offer) {
        SoundOffer.SEND_THE_ORIGINAL -> Triple(
            R.string.sending_sound_send_original,
            R.string.sending_sound_send_original_what,
            SoundChoice.ORIGINAL,
        )
        SoundOffer.CONVERT_IT -> Triple(
            R.string.sending_sound_convert,
            R.string.sending_sound_convert_what,
            SoundChoice.CONVERTED,
        )
    }
    Column {
        TextButton(onClick = { onSound(choice) }, modifier = Modifier.testTag(SENDING_SOUND_TAG)) {
            Text(stringResource(label))
        }
        Text(stringResource(what), style = MaterialTheme.typography.bodySmall)
    }
}

/** They open by themselves only while one hangs or has failed, unless the person chose otherwise for this item. */
@Composable
private fun Steps(sending: Sending, words: SendingWords) {
    var chosen by rememberSaveable(sending.itemId, sending.startedAtMs) { mutableStateOf<Boolean?>(null) }
    val open = chosen ?: sending.needsALook
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Opener(
            open = open,
            onToggle = {
                chosen = !open
                Diag.log("cast", "dewidebug the steps of the card were ${if (open) "closed" else "opened"} by hand")
            },
            show = R.string.sending_steps_show,
            hide = R.string.sending_steps_hide,
            modifier = Modifier.testTag(SENDING_STEPS_TAG),
        ) { room ->
            Column(room) {
                PartTitle(stringResource(R.string.sending_steps))
                if (!open) Text(words.stepsInShort(sending), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (open) {
            val nowMs = nowWhile(sending.steps.any { it.state is StepState.Going || it.state is StepState.Hangs })
            words.steps(sending, nowMs).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** The clock moves once a second, and only while something goes on that is on the screen. */
@Composable
private fun nowWhile(itGoesOn: Boolean): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(itGoesOn) {
        while (itGoesOn) {
            now = System.currentTimeMillis()
            delay(SECOND_MS)
        }
    }
    return now
}

@Composable
private fun Opener(
    open: Boolean,
    onToggle: () -> Unit,
    @StringRes show: Int,
    @StringRes hide: Int,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val label = stringResource(if (open) hide else show)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.heightIn(min = TOUCH).clickable(onClickLabel = label, onClick = onToggle),
    ) {
        content(Modifier.weight(1f))
        Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = label)
    }
}

@Composable
private fun PartTitle(title: String) {
    Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.semantics { heading() })
}

const val SENDING_SENTENCE_TAG: String = "sending-sentence"
const val SENDING_DETAILS_TAG: String = "sending-details"
const val SENDING_STEPS_TAG: String = "sending-steps"
const val SENDING_SOUND_TAG: String = "sending-sound"
const val SENDING_COPY_TAG: String = "sending-copy"
private val TOUCH = 48.dp
private const val SECOND_MS = 1_000L
