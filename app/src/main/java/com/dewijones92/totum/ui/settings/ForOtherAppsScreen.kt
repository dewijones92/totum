package com.dewijones92.totum.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.clock.atTime
import com.dewijones92.totum.doors.AppDoor
import com.dewijones92.totum.doors.AppDoors
import com.dewijones92.totum.doors.DoorChoices
import com.dewijones92.totum.doors.DoorLevel
import com.dewijones92.totum.doors.KnockNote
import com.dewijones92.totum.doors.nameOf
import com.dewijones92.totum.doors.reasonFor
import com.dewijones92.totum.ui.common.BackHeader

@Composable
fun ForOtherAppsScreen(doors: AppDoors, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val choices by doors.switches.choices.collectAsStateWithLifecycle()
    val lately by doors.lately.collectAsStateWithLifecycle()
    Surface(modifier.fillMaxSize()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 80.dp)) {
            BackHeader(stringResource(R.string.doors_name), onBack, scrollsAway = false)
            Words(R.string.doors_intro)
            DoorSwitchRows(choices) { doors.switches.choose(it, "the settings page") }
            SectionTitle(stringResource(R.string.doors_lately))
            if (lately.isEmpty()) Words(R.string.doors_lately_none)
            lately.forEach { LatelyLine(it) }
            DoorLevel.entries.forEach { level -> DoorsOf(level) }
            Words(R.string.doors_never)
        }
    }
}

@Composable
private fun DoorSwitchRows(choices: DoorChoices, choose: (DoorChoices) -> Unit) {
    SwitchRow(
        label = stringResource(R.string.doors_timers),
        summary = stringResource(R.string.doors_timers_summary),
        checked = choices.timers,
        onCheckedChange = { choose(choices.copy(timers = it)) },
    )
    SwitchRow(
        label = stringResource(R.string.doors_steering),
        summary = stringResource(R.string.doors_steering_summary),
        checked = choices.steering,
        onCheckedChange = { choose(choices.copy(steering = it)) },
    )
    SwitchRow(
        label = stringResource(R.string.doors_news),
        summary = stringResource(R.string.doors_news_summary),
        checked = choices.timerNews,
        onCheckedChange = { choose(choices.copy(timerNews = it)) },
    )
}

@Composable
private fun LatelyLine(note: KnockNote) {
    val context = LocalContext.current
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(
            stringResource(
                if (note.answered) R.string.doors_lately_answered else R.string.doors_lately_refused,
                context.atTime(note.atMs),
                context.nameOf(note.asker),
                stringResource(note.door.help),
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        note.refusal?.let {
            Text(
                stringResource(it.reasonFor(note.door)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp),
            )
        }
    }
}

@Composable
private fun DoorsOf(level: DoorLevel) {
    SectionTitle(stringResource(level.words))
    AppDoor.entries.filter { it.level == level }.forEach { door ->
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("$DOOR_TAG-$door"),
        ) {
            Text(stringResource(door.help), style = MaterialTheme.typography.bodyLarge)
            SelectionContainer { Text(door.knock, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun Words(words: Int) = Text(
    stringResource(words),
    style = MaterialTheme.typography.bodyMedium,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
)

internal const val DOOR_TAG = "door"
