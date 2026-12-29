package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.Lesson
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.kids.changeTheJourney
import com.dewijones92.totum.ui.settings.SwitchRow

@Composable
internal fun StoryChoices(corner: KidsCorner, settings: KidsSettings) = Column {
    val journey by corner.journey.collectAsStateWithLifecycle()
    LaunchedEffect(corner) { corner.readTheJourney() }
    Note(stringResource(R.string.kids_story_intro))
    journey?.let { voyage ->
        Chapter.entries.forEach { ChapterCard(it, voyage, corner) }
        Beginning(voyage, corner)
    }
    Box(Modifier.testTag(KIDS_MUSIC_TAG)) {
        SwitchRow(
            label = stringResource(R.string.kids_music),
            summary = stringResource(R.string.kids_music_detail),
            checked = settings.music,
            onCheckedChange = { on -> corner.change("music on=$on") { it.copy(music = on) } },
        )
    }
}

@Composable
private fun ChapterCard(chapter: Chapter, voyage: Voyage, corner: KidsCorner) =
    PageCard(Modifier.testTag("$KIDS_CHAPTER_TAG${chapter.name}")) {
        Text(
            text = "${chapter.look.drawn} ${stringResource(chapter.look.title)}",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        val played = chapter.stops.count { it in voyage.stickers }
        Note(stringResource(R.string.kids_chapter_played, played, chapter.stops.size, voyage.ride + 1))
        val skills = chapter.stops.map { stringResource(it.look.skill) }
        Note(stringResource(R.string.kids_chapter_skills, skills.joinToString("; ")))
        Note(stringResource(R.string.kids_chapter_open))
        FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            chapter.stops.forEach { stop ->
                FilterChip(
                    selected = stop == voyage.train,
                    onClick = {
                        corner.changeTheJourney("the train is put at ${stop.name.lowercase()}") { it.openedAt(stop) }
                    },
                    label = { Text(stringResource(stop.look.title)) },
                    modifier = Modifier.testTag("$KIDS_OPEN_STOP_TAG${stop.name}"),
                )
            }
        }
    }

@Composable
private fun Beginning(voyage: Voyage, corner: KidsCorner) = Column {
    val waits = voyage.lesson != null
    Note(stringResource(if (waits) R.string.kids_lessons_next else R.string.kids_lessons_done))
    if (waits) return@Column
    OutlinedButton(
        onClick = {
            corner.changeTheJourney("the first lessons come again") { it.copy(lesson = Lesson.entries.first()) }
        },
        modifier = Modifier.padding(horizontal = 16.dp).testTag(KIDS_LESSONS_AGAIN_TAG),
    ) { Text(stringResource(R.string.kids_lessons_again)) }
}

internal const val KIDS_CHAPTER_TAG = "kids-chapter-"
internal const val KIDS_OPEN_STOP_TAG = "kids-open-stop-"
internal const val KIDS_MUSIC_TAG = "kids-music"
internal const val KIDS_LESSONS_AGAIN_TAG = "kids-lessons-again"
