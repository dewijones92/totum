package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.StartAgain
import com.dewijones92.totum.ui.common.rememberTelling

@Composable
internal fun StartAgainChoices(corner: KidsCorner) {
    var asking by remember { mutableStateOf<StartAgain?>(null) }
    Column {
        Note(stringResource(R.string.kids_again_stays))
        FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            everyStartAgain.forEach { what ->
                OutlinedButton(onClick = { asking = what }, modifier = Modifier.testTag(tagOf(what))) {
                    Text(nameOf(what))
                }
            }
        }
    }
    asking?.let { what -> Ask(what, onNo = { asking = null }, onYes = startsAgain(corner, what) { asking = null }) }
}

@Composable
private fun startsAgain(corner: KidsCorner, what: StartAgain, onDone: () -> Unit): () -> Unit {
    val telling = rememberTelling()
    val done = stringResource(R.string.kids_again_done)
    val undo = stringResource(R.string.undo)
    return {
        val goBack = corner.startAgain(what)
        onDone()
        if (what == StartAgain.OfEverything) {
            telling.wentWell(done, KidsCorner.TAG)
        } else {
            telling.offer(done, undo, KidsCorner.TAG, SnackbarDuration.Long, onAction = goBack)
        }
    }
}

@Composable
private fun Ask(what: StartAgain, onNo: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onNo,
    text = { Text(questionOf(what), Modifier.verticalScroll(rememberScrollState())) },
    confirmButton = {
        TextButton(onClick = onYes, modifier = Modifier.testTag(KIDS_AGAIN_YES_TAG)) {
            Text(stringResource(R.string.kids_again_yes))
        }
    },
    dismissButton = { TextButton(onClick = onNo) { Text(stringResource(android.R.string.cancel)) } },
)

@Composable
private fun nameOf(what: StartAgain): String = when (what) {
    is StartAgain.OfGame -> "${what.game.look.drawn} ${stringResource(what.game.look.title)}"
    is StartAgain.OfLanguage -> what.language.ownName
    StartAgain.OfTheJourney -> stringResource(R.string.kids_again_journey)
    StartAgain.OfEverything -> stringResource(R.string.kids_again_everything)
}

@Composable
private fun questionOf(what: StartAgain): String {
    val stays = stringResource(R.string.kids_again_stays)
    return when (what) {
        is StartAgain.OfGame -> stringResource(R.string.kids_again_game_ask, nameOf(what), stays)
        is StartAgain.OfLanguage -> stringResource(R.string.kids_again_language_ask, nameOf(what), stays)
        StartAgain.OfTheJourney -> stringResource(R.string.kids_again_journey_ask, stays)
        StartAgain.OfEverything -> stringResource(R.string.kids_again_everything_ask, stays)
    }
}

internal fun tagOf(what: StartAgain): String = KIDS_START_AGAIN_TAG + when (what) {
    is StartAgain.OfGame -> what.game.name
    is StartAgain.OfLanguage -> what.language.code
    StartAgain.OfTheJourney -> "journey"
    StartAgain.OfEverything -> "everything"
}

private val everyStartAgain: List<StartAgain> = Game.entries.map(StartAgain::OfGame) +
    Language.entries.map(StartAgain::OfLanguage) + StartAgain.OfTheJourney + StartAgain.OfEverything

internal const val KIDS_START_AGAIN_TAG = "kids-start-again-"
internal const val KIDS_AGAIN_YES_TAG = "kids-start-again-yes"
