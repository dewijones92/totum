package com.dewijones92.totum.ui.kids

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Movement
import com.dewijones92.totum.kids.Progress
import com.dewijones92.totum.kids.Step
import com.dewijones92.totum.kids.example
import com.dewijones92.totum.kids.holdSize
import com.dewijones92.totum.kids.resize
import com.dewijones92.totum.kids.size

@Composable
internal fun GrowsCard(corner: KidsCorner, languages: Set<Language>, progress: Progress) = PageCard {
    Text(
        text = stringResource(R.string.kids_grows_title),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    Note(stringResource(R.string.kids_grows_intro))
    Movement.entries.forEach { SizeRow(corner, it, languages, progress) }
}

@Composable
private fun SizeRow(corner: KidsCorner, movement: Movement, languages: Set<Language>, progress: Progress) {
    val size = progress.size(movement, languages)
    val name = stringResource(movement.title)
    val tag = "$KIDS_SIZE_TAG${movement.name.lowercase()}"
    val state = when {
        size.held -> R.string.kids_size_held
        movement in progress.sizes -> R.string.kids_size_moves
        else -> R.string.kids_size_not_begun
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Pennants(size.step.ordinal + 1, Step.entries.size, MaterialTheme.colorScheme.outline)
        }
        val example = movement.example(size.step)
        Text(
            text = stringResource(
                R.string.kids_size,
                size.step.ordinal + 1,
                Step.entries.size,
                pluralStringResource(movement.shown, example, example),
            ),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(tag),
        )
        Text(stringResource(state), style = MaterialTheme.typography.bodySmall)
        SetByHand(
            tag = tag,
            step = size.step,
            held = size.held,
            smaller = stringResource(R.string.kids_size_smaller, name),
            larger = stringResource(R.string.kids_size_larger, name),
            onMove = { to -> corner.byHand("a size") { it.resize(movement, to, languages) } },
            onHold = { on -> corner.byHand("a size is held=$on") { it.holdSize(movement, on, languages) } },
        )
    }
}

@get:StringRes
private val Movement.title: Int
    get() = when (this) {
        Movement.TOUCH -> R.string.kids_movement_touch
        Movement.DRAG -> R.string.kids_movement_carry
        Movement.WIPE -> R.string.kids_movement_wipe
        Movement.TURN -> R.string.kids_movement_stir
        Movement.DRAW -> R.string.kids_movement_follow
        Movement.LISTEN -> R.string.kids_movement_listen
    }

@get:PluralsRes
private val Movement.shown: Int
    get() = when (this) {
        Movement.TOUCH -> R.plurals.kids_size_touch
        Movement.DRAG -> R.plurals.kids_size_carry
        Movement.WIPE -> R.plurals.kids_size_wipe
        Movement.TURN -> R.plurals.kids_size_stir
        Movement.DRAW -> R.plurals.kids_size_follow
        Movement.LISTEN -> R.plurals.kids_size_listen
    }

internal const val KIDS_SIZE_TAG = "kids-size-"
