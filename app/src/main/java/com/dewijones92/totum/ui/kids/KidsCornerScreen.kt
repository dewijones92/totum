package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Clips
import com.dewijones92.totum.kids.Credit
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Rounds
import com.dewijones92.totum.kids.Word
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.settings.SectionTitle
import com.dewijones92.totum.ui.settings.SwitchRow

@Composable
fun KidsCornerScreen(container: AppContainer, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val corner = container.kidsCorner
    val settings by corner.settings.collectAsStateWithLifecycle()
    val playing by container.kidLock.locked.collectAsStateWithLifecycle()
    var checking by rememberSaveable { mutableStateOf(Language.WELSH) }
    val clips = remember(checking) { Words.all.map { it to Clip(it.id, checking) }.filter { it.second in Clips.all } }
    DisposableEffect(Unit) { onDispose { corner.voice.stop() } }
    Surface(modifier = modifier.fillMaxSize()) {
        Column {
            BackHeader(stringResource(R.string.kids_title), onBack, scrollsAway = false)
            LazyColumn(Modifier.weight(1f).testTag(KIDS_PAGE_TAG)) {
                item { KidsBanner(Modifier.fillMaxWidth().height(200.dp), rememberSceneClock(watched = !playing)) }
                item { Start(corner, settings) }
                choices(corner, settings)
                item { CheckHeader(checking) { checking = it } }
                items(clips, key = { it.second.key }) { (word, clip) -> ClipRow(corner, settings, word, clip) }
                item { Heading(R.string.kids_credits) }
                item { Note(stringResource(R.string.kids_credits_licence)) }
                items(Clips.credits, key = Credit::key) { CreditText(it) }
                item { Heading(R.string.kids_pictures) }
                item { Note(stringResource(R.string.kids_pictures_credit)) }
            }
        }
    }
}

@Composable
private fun Start(corner: KidsCorner, settings: KidsSettings) {
    val playable = remember(settings) { Rounds(settings).games.isNotEmpty() }
    Column {
        Note(stringResource(R.string.kids_intro))
        Button(
            onClick = { corner.start("the grown-up's page") },
            enabled = playable,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag(KIDS_START_TAG),
        ) {
            Text(
                stringResource(R.string.kids_start),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        }
        if (!playable) Note(stringResource(R.string.kids_nothing_left))
        Note(stringResource(R.string.kids_way_out))
        Note(stringResource(R.string.kids_quiet))
    }
}

private val Language.voicedAs: Int
    get() = when (this) {
        Language.MANDARIN -> R.string.kids_voiced_mandarin
        Language.WELSH -> R.string.kids_voiced_welsh
        Language.ENGLISH -> R.string.kids_voiced_english
    }

private fun LazyListScope.choices(corner: KidsCorner, settings: KidsSettings) {
    item { Heading(R.string.kids_languages) }
    items(Language.entries, key = { "language ${it.code}" }) { language ->
        SwitchRow(
            label = language.ownName,
            summary = stringResource(language.voicedAs),
            checked = language in settings.languages,
            onCheckedChange = { on -> corner.change("${language.code} on=$on") { it.with(language, on) } },
        )
    }
    item { Note(stringResource(R.string.kids_languages_detail)) }
    item { Heading(R.string.kids_games) }
    items(Game.entries, key = { "game ${it.name}" }) { game ->
        SwitchRow(
            label = "${game.drawn} ${stringResource(game.title)}",
            summary = stringResource(game.detail),
            checked = game in settings.games,
            onCheckedChange = { on -> corner.change("${game.name.lowercase()} on=$on") { it.with(game, on) } },
        )
    }
}

@Composable
private fun CheckHeader(checking: Language, onCheck: (Language) -> Unit) {
    Column {
        Heading(R.string.kids_check)
        Note(stringResource(R.string.kids_check_detail))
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
private fun ClipRow(corner: KidsCorner, settings: KidsSettings, word: Word, clip: Clip) {
    val out = settings.leavesOut(clip)
    val said = listOfNotNull(
        word.written.getValue(clip.language),
        word.pinyin.takeIf { clip.language == Language.MANDARIN },
    ).joinToString(" ")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
    ) {
        IconButton(onClick = { corner.voice.say(listOf(clip)) }) {
            Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.kids_play, said))
        }
        Column(Modifier.weight(1f)) {
            val english = word.written.getValue(Language.ENGLISH)
            Text(
                text = if (clip.language == Language.ENGLISH) said else "$said · $english",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = stringResource(R.string.kids_voice_by, Clips.creditFor(clip).author),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(
            onClick = { corner.change("${clip.key} left out=${!out}") { it.leavingOut(clip, !out) } },
            modifier = Modifier.testTag("$KIDS_LEAVE_OUT_TAG${clip.key}"),
        ) { Text(stringResource(if (out) R.string.kids_put_back else R.string.kids_leave_out)) }
    }
}

@Composable
private fun CreditText(credit: Credit) = Note(
    stringResource(
        R.string.kids_credit,
        credit.work,
        credit.author,
        credit.licence,
        credit.changes,
        credit.link,
        credit.licenceLink,
    ),
)

@Composable
private fun Heading(title: Int) = SectionTitle(stringResource(title))

@Composable
private fun Note(text: String) = Text(
    text = text,
    style = MaterialTheme.typography.bodyMedium,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
)

internal const val KIDS_PAGE_TAG = "kids-page"
internal const val KIDS_START_TAG = "kids-start"
internal const val KIDS_CHECK_TAG = "kids-check-"
internal const val KIDS_LEAVE_OUT_TAG = "kids-leave-out-"
