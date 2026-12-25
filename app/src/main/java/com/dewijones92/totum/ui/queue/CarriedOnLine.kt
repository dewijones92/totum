package com.dewijones92.totum.ui.queue

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.CarriedOn
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.ui.common.formatClock
import kotlin.time.Duration.Companion.milliseconds

internal fun TargetState.carriedOnNow(): CarriedOn? = carriedOn?.takeIf { it.itemId == current?.item?.itemId }

@Composable
internal fun nameOfThisPhone(targets: TargetsRepository): String? {
    val name by produceState<String?>(null, targets) { value = targets.requesterNow().label }
    return name
}

@Composable
internal fun carriedOnWords(carriedOn: CarriedOn?, me: String?): String? {
    if (carriedOn == null || me == null) return null
    val at = formatClock(carriedOn.fromMs.milliseconds)
    return when (val sender = carriedOn.sentBy) {
        null -> stringResource(R.string.target_carried_on_here, at)
        me -> stringResource(R.string.target_carried_on_yours, at)
        else -> stringResource(R.string.target_carried_on_theirs, at, sender)
    }
}

@Composable
internal fun CarriedOnLine(targets: TargetsRepository, state: TargetState) {
    val carriedOn = state.carriedOnNow() ?: return
    val me = nameOfThisPhone(targets)
    val words = carriedOnWords(carriedOn, me) ?: return
    Text(
        words,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.testTag(CARRIED_ON_TAG),
    )
    TextButton(onClick = { targets.act(state.target.id, TargetControl(TargetAction.SEEK, positionMs = 0)) }) {
        Text(stringResource(R.string.target_from_the_start))
    }
    LaunchedEffect(state.target.id, carriedOn) {
        Diag.log(
            "targets",
            "dewidebug ${state.target.id}: says that ${carriedOn.itemId} carried on from ${carriedOn.fromMs}ms " +
                "[left here=${carriedOn.sentBy == null} from this phone=${carriedOn.sentBy == me}]",
        )
    }
}

const val CARRIED_ON_TAG = "target-carried-on"
