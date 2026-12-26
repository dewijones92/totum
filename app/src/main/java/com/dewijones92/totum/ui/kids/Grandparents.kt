package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Clips
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Word
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.kids.Words

@Composable
internal fun Grandparents(corner: KidsCorner, settings: KidsSettings, recorder: Recorder) = Column {
    val more = settings.languages.filter { Words.pairs(it).isNotEmpty() }
    if (more.isNotEmpty()) Note(stringResource(R.string.kids_grandparents))
    more.forEach { language ->
        FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            (listOf(null) + Words.pairs(language)).forEach { pair ->
                val both = remember(language, pair) {
                    of(language, pair).joinToString(" · ") { it.writtenIn(language) }
                }
                FilterChip(
                    selected = settings.grandparents[language] == pair,
                    onClick = {
                        corner.change("${language.code} grandparents=${pair ?: "usual"}") { it.with(language, pair) }
                    },
                    label = { Text(both, style = LocalTextStyle.current.copy(localeList = language.letters)) },
                    leadingIcon = { Flag(language, 20.dp) },
                    modifier = Modifier.testTag("$KIDS_PAIR_TAG${language.code}-${pair ?: "usual"}"),
                )
            }
        }
        val silent = remember(language) {
            Words.pairs(language).flatMap { of(language, it) }.filter { it.clip(language) !in Clips.all }
        }
        silent.forEach { word ->
            if (word.clip(language) !in recorder.kept) {
                Note(stringResource(R.string.kids_grandparents_silent, word.writtenIn(language)))
            }
            WordVoice(word, language, settings, recorder)
        }
    }
}

private fun of(language: Language, pair: String?): List<Word> =
    KidsSettings().with(language, pair).words.filter { it.id in GRANDPARENTS }

private val GRANDPARENTS = setOf(WordId("grandma"), WordId("grandad"))
internal const val KIDS_PAIR_TAG = "kids-grandparents-"
