package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.diagnostics.quick.KeepOutOfReports
import com.dewijones92.totum.kids.Clips
import com.dewijones92.totum.kids.Credit
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Reading
import com.dewijones92.totum.kids.VisitLength
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.settings.SectionTitle
import com.dewijones92.totum.ui.settings.SwitchRow

@Composable
fun KidsCornerScreen(container: AppContainer, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val corner = container.kidsCorner
    val settings by corner.settings.collectAsStateWithLifecycle()
    val playing by container.kidLock.locked.collectAsStateWithLifecycle()
    var checking by rememberSaveable { mutableStateOf(Language.WELSH) }
    val recorder = rememberRecorder(corner, container.ownVoice)
    val progress by corner.progress.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf<PageGroup?>(null) }
    val driver by corner.driver.seen.collectAsStateWithLifecycle()
    LaunchedEffect(corner) { corner.driver.open() }
    if (driver.driver.there) KeepOutOfReports()
    CompositionLocalProvider(LocalDriver provides driver) {
        Page(corner, settings, playing, recorder, OpenGroup(open) { open = it }, onBack, modifier) { groups ->
            group(PageGroup.GOING, groups) { howItIsGoing(corner, settings, progress) }
            group(PageGroup.STORY, groups) { item { StoryChoices(corner, settings) } }
            group(PageGroup.GAMES, groups, { gamesOn(settings) }) { gameChoices(corner, settings) }
            group(PageGroup.WORDS, groups) { wordChoices(corner, settings, recorder, checking) { checking = it } }
            group(PageGroup.VISITS, groups) { item { VisitChoices(corner, settings) } }
            group(PageGroup.AGAIN, groups) { item { StartAgainChoices(corner) } }
            group(PageGroup.CREDITS, groups) { credits() }
        }
    }
}

@Composable
private fun Page(
    corner: KidsCorner,
    settings: KidsSettings,
    playing: Boolean,
    recorder: Recorder,
    groups: OpenGroup,
    onBack: () -> Unit,
    modifier: Modifier,
    content: LazyListScope.(OpenGroup) -> Unit,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column {
            BackHeader(stringResource(R.string.kids_title), onBack, scrollsAway = false)
            LazyColumn(Modifier.weight(1f).testTag(KIDS_PAGE_TAG)) {
                item {
                    val clock = rememberSceneClock(watched = !playing)
                    KidsBanner(Modifier.fillMaxWidth().height(200.dp), clock, rememberWardrobe(corner)) {}
                }
                item { Start(corner, settings, recorder) }
                item { if (LocalDriver.current.known) DriverChoices(corner.driver, recorder) }
                content(groups)
            }
        }
    }
}

@Composable
private fun gamesOn(settings: KidsSettings): String =
    settings.games.size.let { pluralStringResource(R.plurals.kids_group_games_detail, it, it) }

private fun LazyListScope.credits() {
    item { Heading(R.string.kids_credits) }
    item { Note(stringResource(R.string.kids_credits_licence)) }
    items(Clips.credits, key = Credit::key) { CreditText(it) }
    item { Heading(R.string.kids_pictures) }
    item { Note(stringResource(R.string.kids_pictures_credit)) }
    item { Note(stringResource(R.string.kids_flags_credit)) }
}

@Composable
private fun VisitChoices(corner: KidsCorner, settings: KidsSettings) = Column {
    FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        VisitLength.entries.forEach { length ->
            FilterChip(
                selected = length == settings.visit,
                onClick = { corner.change("a visit is ${length.name.lowercase()}") { it.copy(visit = length) } },
                label = {
                    Text(
                        length.minutes?.let { pluralStringResource(R.plurals.kids_visit_minutes, it, it) }
                            ?: stringResource(R.string.kids_visit_no_limit),
                    )
                },
                modifier = Modifier.testTag("$KIDS_VISIT_TAG${length.name}"),
            )
        }
    }
    Note(stringResource(R.string.kids_visit_detail))
}

@Composable
private fun Start(corner: KidsCorner, settings: KidsSettings, recorder: Recorder) {
    val playable = remember(settings, recorder.kept) { corner.rounds().games.isNotEmpty() }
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

private fun LazyListScope.wordChoices(
    corner: KidsCorner,
    settings: KidsSettings,
    recorder: Recorder,
    checking: Language,
    onCheck: (Language) -> Unit,
) {
    item { Heading(R.string.kids_languages) }
    items(Language.entries, key = { "language ${it.code}" }) { language ->
        SwitchRow(
            label = language.ownName,
            summary = stringResource(language.voicedAs),
            checked = language in settings.languages,
            onCheckedChange = { on -> corner.change("${language.code} on=$on") { it.with(language, on) } },
            leading = { Flag(language, 36.dp, Modifier.padding(end = 16.dp)) },
        )
    }
    item { Note(stringResource(R.string.kids_languages_detail)) }
    item { Grandparents(corner, settings, recorder) }
    item { WrittenChoices(corner, settings) }
    item { CheckHeader(checking, onCheck) }
    items(settings.words, key = { it.clip(checking).key }) { WordVoice(it, checking, settings, recorder) }
    item { DeleteAllRecordings(recorder) }
}

private fun LazyListScope.gameChoices(corner: KidsCorner, settings: KidsSettings) {
    items(Game.entries, key = { "game ${it.name}" }) { game ->
        SwitchRow(
            label = "${game.look.drawn} ${stringResource(game.look.title)}",
            summary = stringResource(game.look.detail),
            checked = game in settings.games,
            onCheckedChange = { on -> corner.change("${game.name.lowercase()} on=$on") { it.with(game, on) } },
        )
    }
}

@Composable
private fun WrittenChoices(corner: KidsCorner, settings: KidsSettings) = Column {
    SwitchRow(
        label = stringResource(R.string.kids_written),
        summary = stringResource(R.string.kids_written_detail),
        checked = settings.written,
        onCheckedChange = { on -> corner.change("written words on=$on") { it.copy(written = on) } },
    )
    if (settings.written && Language.MANDARIN in settings.languages) {
        Note(stringResource(R.string.kids_reading))
        FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            Reading.entries.forEach { reading ->
                FilterChip(
                    selected = reading == settings.reading,
                    onClick = { corner.change("reading=${reading.name.lowercase()}") { it.copy(reading = reading) } },
                    label = { Text(stringResource(reading.label)) },
                    modifier = Modifier.testTag("$KIDS_READING_TAG${reading.name}"),
                )
            }
        }
    }
}

private val Reading.label: Int
    get() = when (this) {
        Reading.PINYIN -> R.string.kids_reading_pinyin
        Reading.ZHUYIN -> R.string.kids_reading_zhuyin
        Reading.NONE -> R.string.kids_reading_none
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
internal fun Heading(title: Int) = SectionTitle(stringResource(title))

@Composable
internal fun Note(text: String) = Text(
    text = text,
    style = MaterialTheme.typography.bodyMedium,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
)

internal const val KIDS_READING_TAG = "kids-reading-"
internal const val KIDS_VISIT_TAG = "kids-visit-"
internal const val KIDS_PAGE_TAG = "kids-page"
internal const val KIDS_START_TAG = "kids-start"
