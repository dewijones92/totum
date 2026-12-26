package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Clips
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Progress
import com.dewijones92.totum.kids.Word
import com.dewijones92.totum.kids.WordSet
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.ui.common.rememberTelling

internal enum class WordShelf(val title: Int) {
    AGAIN(R.string.kids_words_again),
    PRACTISED(R.string.kids_words_practised),
    FOUND(R.string.kids_words_found),
    HEARD(R.string.kids_words_heard),
    TO_COME(R.string.kids_words_to_come),
}

internal fun shelfOf(clip: Clip, progress: Progress): WordShelf {
    val word = progress.word(clip)
    return when {
        progress.practises(clip) -> WordShelf.PRACTISED
        word.again -> WordShelf.AGAIN
        word.firstTries.isNotEmpty() -> WordShelf.FOUND
        word.heard -> WordShelf.HEARD
        else -> WordShelf.TO_COME
    }
}

@Composable
internal fun WordsCard(corner: KidsCorner, settings: KidsSettings, progress: Progress) {
    val languages = Language.entries.filter { it in settings.languages }
    var shown by rememberSaveable { mutableStateOf<Language?>(null) }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val language = shown?.takeIf { it in languages } ?: languages.firstOrNull() ?: return
    val words = settings.words.filter { it.set !in NOT_ASKED }
    val shelves = words.groupBy { shelfOf(it.clip(language), progress) }
    PageCard {
        Text(
            text = stringResource(R.string.kids_words_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            languages.forEach {
                FilterChip(
                    selected = it == language,
                    onClick = { shown = it },
                    label = { Text(it.ownName) },
                    leadingIcon = { Flag(it, 20.dp) },
                    modifier = Modifier.testTag("$KIDS_WORDS_OF_TAG${it.code}"),
                )
            }
        }
        val met = words.count { progress.word(it.clip(language)).heard }
        Note(pluralStringResource(R.plurals.kids_words_met, met, met))
        WordShelf.entries.forEach { shelf ->
            Shelf(shelf, shelves[shelf].orEmpty(), language, picked) { clip ->
                picked = clip.key.takeIf { it != picked }
                if (picked != null) corner.hear(clip)
            }
            if (shelf == WordShelf.PRACTISED && progress.practised.isNotEmpty()) EmptyTheList(corner)
            shelves[shelf].orEmpty().map { it.clip(language) }.firstOrNull { it.key == picked }
                ?.let { AboutTheWord(it, corner, settings, progress) }
        }
    }
}

@Composable
private fun Shelf(
    shelf: WordShelf,
    words: List<Word>,
    language: Language,
    picked: String?,
    onPick: (Clip) -> Unit,
) {
    if (words.isEmpty()) return
    Note(stringResource(shelf.title))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = 16.dp).testTag("$KIDS_SHELF_TAG${shelf.name}"),
    ) {
        words.forEach { word ->
            val clip = word.clip(language)
            FilterChip(
                selected = clip.key == picked,
                onClick = { onPick(clip) },
                label = {
                    Text(
                        text = Words.written(clip),
                        style = MaterialTheme.typography.bodyLarge.copy(localeList = language.letters),
                    )
                },
                leadingIcon = { Drawn(word.pictures.first(), 28.dp) },
                modifier = Modifier.testTag("$KIDS_PAGE_WORD_TAG${clip.key}"),
            )
        }
    }
}

@Composable
private fun EmptyTheList(corner: KidsCorner) {
    val telling = rememberTelling()
    val emptied = stringResource(R.string.kids_practise_emptied)
    val undo = stringResource(R.string.undo)
    TextButton(
        onClick = {
            val before = corner.progress.value.practised
            corner.byHand("the list to practise was emptied") { it.practisingNothing() }
            telling.offer(emptied, undo, KidsCorner.TAG) {
                corner.byHand("the list to practise is back") { it.copy(practised = before) }
            }
        },
        modifier = Modifier.padding(horizontal = 8.dp).testTag(KIDS_EMPTY_THE_LIST_TAG),
    ) { Text(stringResource(R.string.kids_practise_empty)) }
}

@Composable
private fun AboutTheWord(clip: Clip, corner: KidsCorner, settings: KidsSettings, progress: Progress) =
    Column(Modifier.padding(horizontal = 8.dp).testTag(KIDS_ABOUT_THE_WORD_TAG)) {
        val tries = progress.word(clip).firstTries
        val practised = progress.practises(clip)
        val full = !practised && !progress.canPractiseMore(clip.language)
        val out = settings.leavesOut(clip)
        Note(
            if (tries.isEmpty()) {
                stringResource(R.string.kids_word_not_asked)
            } else {
                stringResource(R.string.kids_word_first_try, tries.count { it }, tries.size)
            },
        )
        if (full) Note(stringResource(R.string.kids_practise_full))
        FlowRow {
            TextButton(
                onClick = { corner.byHand("a word to practise=${!practised}") { it.practising(clip, !practised) } },
                enabled = !full,
                modifier = Modifier.testTag(KIDS_PRACTISE_TAG),
            ) { Text(stringResource(if (practised) R.string.kids_practise_stop else R.string.kids_practise)) }
            if (clip in Clips.all) {
                TextButton(
                    onClick = { corner.change("${clip.key} left out=${!out}") { it.leavingOut(clip, !out) } },
                ) { Text(stringResource(if (out) R.string.kids_put_back else R.string.kids_leave_out)) }
            }
        }
    }

private val NOT_ASKED = setOf(WordSet.NUMBERS, WordSet.GREETING, WordSet.JOURNEY, WordSet.EVENING)
internal const val KIDS_WORDS_OF_TAG = "kids-words-of-"
internal const val KIDS_SHELF_TAG = "kids-shelf-"
internal const val KIDS_PAGE_WORD_TAG = "kids-page-word-"
internal const val KIDS_ABOUT_THE_WORD_TAG = "kids-about-the-word"
internal const val KIDS_PRACTISE_TAG = "kids-practise"
internal const val KIDS_EMPTY_THE_LIST_TAG = "kids-empty-the-list"
