package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.labels.LabelBook
import com.dewijones92.totum.data.labels.voices.VoicesDisplay
import com.dewijones92.totum.data.labels.voices.VoicesNotebook
import com.dewijones92.totum.data.labels.voices.VoicesOutcome
import com.dewijones92.totum.data.labels.voices.voicesDisplay
import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.KnownLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.Told
import com.dewijones92.totum.domain.Voices
import com.dewijones92.totum.domain.canHaveLabels
import com.dewijones92.totum.domain.labelledMaker
import com.dewijones92.totum.domain.pillar

internal val LocalItemLabels = compositionLocalOf<State<KnownLabels>> { mutableStateOf(KnownLabels()) }

internal val LocalLabelBook = staticCompositionLocalOf<LabelBook?> { null }

internal val LocalVoicesNotebook = compositionLocalOf<State<VoicesNotebook>> { mutableStateOf(VoicesNotebook()) }

internal val LocalAskWhoTalks = compositionLocalOf<State<Boolean>> { mutableStateOf(false) }

@Composable
internal fun labelsOf(item: MediaItem): ItemLabels = LocalItemLabels.current.value.of(item)

/** What a row says of the labels of [item]: conversation, one person, waiting, cannot tell, and clip (ADR 343). */
@Composable
internal fun labelLine(item: MediaItem, pillar: MediaKind = item.pillar): String? {
    val labels = labelsOf(item)
    val voices = voicesDisplay(
        item = item,
        pillar = pillar,
        labels = labels,
        asked = askedAtHomeOf(item),
        askWhoTalks = LocalAskWhoTalks.current.value,
    )?.let { stringResource(it.labelRes) }
    return listOfNotNull(
        voices,
        stringResource(R.string.label_clip).takeIf { labels.isClip },
    ).joinToString(" · ").ifEmpty { null }
}

private val VoicesDisplay.labelRes: Int
    get() = when (this) {
        VoicesDisplay.CONVERSATION -> R.string.label_conversation
        VoicesDisplay.ONE_PERSON -> R.string.label_one
        VoicesDisplay.WAITING -> R.string.label_waiting
        VoicesDisplay.CANNOT_TELL -> R.string.label_cannot_tell
    }

@Composable
internal fun whoTalks(told: Told<Voices>?, asked: VoicesOutcome? = null, waiting: Boolean = false): String =
    when (told?.answer) {
        Voices.SEVERAL -> R.string.label_several
        Voices.ONE -> R.string.label_one
        null -> if (waiting) R.string.label_waiting else R.string.label_cannot_tell
    }.saidBy(told) + asked?.takeIf { told == null }?.why()?.let { "\n" + stringResource(it) }.orEmpty()

/** How asking the AI at home ended for [item], if it was asked. */
@Composable
internal fun askedAtHomeOf(item: MediaItem): VoicesOutcome? =
    LocalVoicesNotebook.current.value.notes[item.id.value]?.outcome

private fun VoicesOutcome.why(): Int? = when (this) {
    VoicesOutcome.SEVERAL, VoicesOutcome.ONE -> null
    VoicesOutcome.NOT_SAID -> R.string.label_why_not_sure
    VoicesOutcome.NOT_ENGLISH -> R.string.label_why_not_english
    VoicesOutcome.TOO_SHORT -> R.string.label_why_too_short
    VoicesOutcome.NEARLY_ALL_SKIPPED -> R.string.label_why_all_adverts
    VoicesOutcome.NO_TRANSCRIPT -> R.string.label_why_no_transcript
    VoicesOutcome.NO_TRANSCRIPT_YET -> R.string.label_why_no_transcript_yet
    VoicesOutcome.TRANSCRIPT_NOT_FETCHED -> R.string.label_why_transcript_later
    VoicesOutcome.NO_ANSWER -> R.string.label_why_no_answer
    VoicesOutcome.SECTIONS_NOT_FETCHED -> R.string.label_why_adverts_later
}

@Composable
internal fun fromALonger(told: Told<Clip>?): String = when (told?.answer) {
    is Clip.Of -> R.string.label_clip
    Clip.Not -> R.string.label_whole
    null -> R.string.label_cannot_tell
}.saidBy(told)

@Composable
private fun Int.saidBy(told: Told<*>?): String {
    val who = when (told?.by) {
        LabelSource.YOU -> R.string.label_by_you
        LabelSource.SHOW -> R.string.label_by_show
        LabelSource.DESCRIPTION -> R.string.label_by_words
        LabelSource.AI -> R.string.label_by_ai
        null -> return stringResource(this)
    }
    return stringResource(this) + "\n" + stringResource(who)
}

/** In the item's own menu: what a person says goes before everything else, and can be taken back. */
@Composable
internal fun SetLabelsSection(item: MediaItem) {
    val book = LocalLabelBook.current ?: return
    if (!item.canHaveLabels) return
    var open by remember(item.id) { mutableStateOf(false) }
    SheetRow(Icons.AutoMirrored.Outlined.Label, stringResource(R.string.label_set), SET_LABELS_TAG) { open = !open }
    if (!open) return
    val known = LocalItemLabels.current.value
    val mine = known.ofItems[item.id]?.byHand ?: Said()
    val source = item.labelledMaker
    val always = source?.let(known.ofSources::get)?.byHand ?: Said()
    Column(Modifier.padding(horizontal = 24.dp).testTag(SET_LABELS_LIST_TAG)) {
        Choices(
            R.string.item_fact_who_talks,
            listOf(Voices.SEVERAL to R.string.label_several, Voices.ONE to R.string.label_one),
            mine.voices,
        ) { answer -> book.setByHand(item) { it.copy(voices = answer) } }
        Choices(
            R.string.item_fact_clip,
            listOf(Clip.Of() to R.string.label_clip, Clip.Not to R.string.label_whole),
            mine.clip,
        ) { answer -> book.setByHand(item) { it.copy(clip = answer) } }
        val maker = item.author ?: stringResource(R.string.label_this_maker)
        if (source != null && mine.over(always) != always) {
            FilterChip(
                selected = false,
                onClick = { book.alwaysAs(item) },
                label = { Text(stringResource(R.string.label_always, maker)) },
            )
        }
        if (!always.isEmpty) {
            FilterChip(
                selected = true,
                onClick = { book.notAlways(item) },
                label = { Text(stringResource(R.string.label_always_on, maker, always.answers())) },
            )
        }
    }
}

@Composable
private fun Said.answers(): String = listOfNotNull(
    voices?.let { if (it == Voices.SEVERAL) R.string.label_several else R.string.label_one },
    clip?.let { if (it is Clip.Of) R.string.label_clip else R.string.label_whole },
).map { stringResource(it) }.joinToString(" · ")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T : Any> Choices(title: Int, answers: List<Pair<T, Int>>, chosen: T?, onChoose: (T?) -> Unit) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf(null to R.string.label_let_totum) + answers).forEach { (answer, words) ->
            FilterChip(
                selected = answer == chosen,
                onClick = { onChoose(answer) },
                label = { Text(stringResource(words)) },
            )
        }
    }
}

internal const val SET_LABELS_TAG = "set-labels"
internal const val SET_LABELS_LIST_TAG = "set-labels-list"
