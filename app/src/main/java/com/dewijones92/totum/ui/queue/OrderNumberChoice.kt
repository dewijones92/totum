package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag

/** [ask] opens the choice: a hold on a row of the queue, a touch on the number of a row of the Refine page. */
internal class OrderNumberChoice(val ask: () -> Unit, val label: String)

@Composable
internal fun OrderPicks.numberChoiceFor(id: String, row: String): OrderNumberChoice? {
    var asking by remember(id) { mutableStateOf(false) }
    val label = stringResource(R.string.queue_in_order_choose_action)
    LaunchedEffect(active) { if (!active) asking = false }
    if (!active) return null
    if (asking) {
        OrderNumberDialog(
            choices = choices(id),
            current = numberOf(id),
            onDismiss = {
                asking = false
                Diag.log("queue", "dewidebug put in order on $queueName: $id ($row) chose no number, nothing changed")
            },
            onPick = { number ->
                asking = false
                place(id, number)
            },
        )
    }
    return OrderNumberChoice(
        ask = {
            Diag.log(
                "queue",
                "dewidebug put in order on $queueName: $id ($row) asked for its number, offering ${choices(id)} " +
                    "[its number=${numberOf(id) ?: "none"} numbered=${ids.size}]",
            )
            asking = true
        },
        label = label,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrderNumberDialog(choices: IntRange, current: Int?, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(ORDER_NUMBER_CHOICE_TAG),
        title = { Text(stringResource(R.string.queue_in_order_choose_title)) },
        text = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                choices.forEach { number -> OrderNumberButton(number, number == current) { onPick(number) } }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag(ORDER_NUMBER_CHOICE_CANCEL_TAG)) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun OrderNumberButton(number: Int, isCurrent: Boolean, onClick: () -> Unit) {
    val spoken = stringResource(R.string.queue_in_order_choose_number_spoken, number)
    val itsNumber = stringResource(R.string.queue_in_order_choose_current_state)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .testTag(orderNumberChoiceTag(number))
            .semantics {
                contentDescription = spoken
                if (isCurrent) stateDescription = itsNumber
            }
            .size(ORDER_NUMBER_TOUCH)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        OrderNumberCircle(number, filled = isCurrent)
    }
}

fun orderNumberChoiceTag(number: Int) = "queue-order-number-choice-$number"

const val ORDER_NUMBER_CHOICE_TAG = "queue-order-number-choice"
const val ORDER_NUMBER_CHOICE_CANCEL_TAG = "queue-order-number-choice-cancel"
private val ORDER_NUMBER_TOUCH = 48.dp
