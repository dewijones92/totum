package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.Ladder
import com.dewijones92.totum.kids.Level
import com.dewijones92.totum.kids.Progress
import com.dewijones92.totum.kids.Reward
import com.dewijones92.totum.kids.Skill
import com.dewijones92.totum.kids.Step
import java.time.LocalDate

internal fun LazyListScope.howItIsGoing(corner: KidsCorner, settings: KidsSettings, progress: Progress) {
    item { Note(stringResource(R.string.kids_going_intro)) }
    items(Game.entries.filter { it in settings.games }, key = { "going ${it.name}" }) { game ->
        GameCard(corner, game, settings, progress)
    }
    if (progress.rewards.isNotEmpty()) item { RewardsCard(progress.rewards) }
    item { WordsCard(corner, settings, progress) }
    item { JourneyCard(corner) }
}

@Composable
internal fun PageCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Card(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(vertical = 12.dp)) { content() }
    }

@Composable
private fun GameCard(corner: KidsCorner, game: Game, settings: KidsSettings, progress: Progress) {
    val skills = Skill.all(game).filter { it.language == null || it.language in settings.languages }
    val title = stringResource(game.look.title)
    PageCard {
        Text(
            text = "${game.look.drawn} $title",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        val day = skills.mapNotNull { progress.level(it).day }.maxOrNull()
        Note(stringResource(playedWhen(day, LocalDate.now().toEpochDay())))
        skills.forEach { skill -> LevelRow(corner, title, skill, progress.level(skill)) }
    }
}

internal fun playedWhen(day: Long?, today: Long): Int = when {
    day == null -> R.string.kids_played_never
    day >= today -> R.string.kids_played_today
    day == today - 1 -> R.string.kids_played_yesterday
    day > today - DAYS_IN_A_WEEK -> R.string.kids_played_week
    else -> R.string.kids_played_before
}

@Composable
private fun LevelRow(corner: KidsCorner, game: String, skill: Skill, level: Level) {
    val whose = skill.language?.ownName ?: stringResource(R.string.kids_level_every_language)
    val tag = "$KIDS_LEVEL_TAG${skill.key}"
    fun move(to: Step) = corner.byHand("a level") { it.set(skill, to) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            skill.language?.let { Flag(it, 24.dp) }
            Text(whose, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.widthIn(min = 80.dp))
            Pennants(level.step.ordinal + 1, Step.entries.size, MaterialTheme.colorScheme.outline)
        }
        Text(
            text = stringResource(
                R.string.kids_level,
                level.step.ordinal + 1,
                Step.entries.size,
                whatItIs(skill.game, level.step),
            ),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(tag),
        )
        Row(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            FilledTonalIconButton(
                onClick = { move(level.step.down()) },
                enabled = level.step != Step.FIRST,
                modifier = Modifier.testTag("$tag-down"),
            ) { Icon(Icons.Filled.Remove, stringResource(R.string.kids_level_easier, game, whose)) }
            FilledTonalIconButton(
                onClick = { move(level.step.up()) },
                enabled = level.step != Step.entries.last(),
                modifier = Modifier.testTag("$tag-up"),
            ) { Icon(Icons.Filled.Add, stringResource(R.string.kids_level_harder, game, whose)) }
            FilterChip(
                selected = level.held,
                onClick = { corner.byHand("a level is held=${!level.held}") { it.hold(skill, !level.held) } },
                label = { Text(stringResource(R.string.kids_level_hold)) },
                modifier = Modifier.testTag("$tag-hold"),
            )
        }
    }
}

@Composable
private fun whatItIs(game: Game, step: Step): String {
    val rung = Ladder.rung(game, step)
    return when {
        rung == null -> Ladder.newWords(step).let { pluralStringResource(R.plurals.kids_level_listen, it, it) }
        game == Game.FIND && rung.alike ->
            pluralStringResource(R.plurals.kids_level_find_alike, rung.sizes.last, rung.sizes.last)
        game == Game.COUNT && rung.grouped -> stringResource(R.string.kids_level_count_grouped, rung.sizes.last)
        game == Game.COUNT -> stringResource(R.string.kids_level_count, rung.sizes.last)
        game == Game.PAIRS && rung.alike ->
            pluralStringResource(R.plurals.kids_level_pairs_alike, rung.sizes.last, rung.sizes.last)
        game == Game.PAIRS -> rung.sizes.last.let { pluralStringResource(R.plurals.kids_level_pairs, it, it) }
        else -> rung.sizes.last.let { pluralStringResource(R.plurals.kids_level_find, it, it) }
    }
}

@Composable
private fun RewardsCard(rewards: Set<Reward>) = PageCard(Modifier.testTag(KIDS_REWARDS_CARD_TAG)) {
    Text(
        text = stringResource(R.string.kids_rewards_title),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    Reward.entries.filter { it in rewards }.forEach { reward ->
        Note(stringResource(reward.label))
    }
}

private val Reward.label: Int
    get() = when (this) {
        Reward.STAR_TRAIL -> R.string.kids_reward_star_trail
        Reward.FESTIVE_BUNTING -> R.string.kids_reward_bunting
        Reward.GOLDEN_WHEEL -> R.string.kids_reward_golden_wheel
        Reward.RAINBOW_STEAM -> R.string.kids_reward_rainbow_steam
    }

@Composable
private fun JourneyCard(corner: KidsCorner) = PageCard(Modifier.testTag(KIDS_JOURNEY_CARD_TAG)) {
    val journey by corner.journey.collectAsStateWithLifecycle()
    Text(
        text = stringResource(R.string.kids_journey_title),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    journey?.let { Note(stringResource(R.string.kids_journey_at, stringResource(it.train.title))) }
}

internal const val KIDS_LEVEL_TAG = "kids-level-"
internal const val KIDS_JOURNEY_CARD_TAG = "kids-journey-card"
internal const val KIDS_REWARDS_CARD_TAG = "kids-rewards-card"
private const val DAYS_IN_A_WEEK = 7
