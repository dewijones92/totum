package com.dewijones92.totum.ui.queue

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import kotlin.math.abs

@Stable
class OrderPicks internal constructor(val queueName: String, private val state: MutableState<List<String>?>) {
    val active: Boolean get() = state.value != null

    val ids: List<String> get() = state.value.orEmpty()

    fun numberOf(id: String): Int? = ids.indexOf(id).takeIf { it >= 0 }?.plus(1)

    fun begin(first: List<String>, why: String) {
        state.value = first.distinct()
        Diag.log("queue", "dewidebug put in order on $queueName: numbering started ($why) with ${first.size} numbered")
    }

    fun toggle(id: String) {
        val before = ids
        val at = before.indexOf(id)
        state.value = if (at >= 0) before - id else before + id
        val what = if (at >= 0) {
            "lost number ${at + 1}, ${before.size - at - 1} later number(s) moved down"
        } else {
            "numbered ${before.size + 1}"
        }
        Diag.log("queue", "dewidebug put in order on $queueName: $id $what [numbered=${state.value?.size}]")
    }

    fun choices(id: String): IntRange = 1..(if (numberOf(id) != null) ids.size else ids.size + 1)

    fun place(id: String, number: Int) {
        val said = "dewidebug put in order on $queueName: $id"
        if (!active) {
            Diag.log("queue", "$said asked for number $number while not numbering, ignored")
            return
        }
        val before = ids
        val from = numberOf(id)
        val allowed = choices(id)
        val to = number.coerceIn(allowed)
        if (to != number) {
            val range = "${allowed.first}..${allowed.last}"
            Diag.log("queue", "$said asked for number $number, outside $range, so it takes $to")
        }
        if (from == to) {
            Diag.log("queue", "$said is already number $to, nothing moved [numbered=${before.size}]")
            return
        }
        state.value = (before - id).toMutableList().apply { add(to - 1, id) }
        val moved = if (from == null) before.size - to + 1 else abs(from - to)
        val had = from?.let { "number $it" } ?: "no number"
        Diag.log("queue", "$said chose number $to (had $had), $moved other row(s) moved [numbered=${ids.size}]")
    }

    fun clear() {
        Diag.log("queue", "dewidebug put in order on $queueName: cleared ${ids.size} number(s), still numbering")
        state.value = emptyList()
    }

    fun cancel(why: String) {
        if (!active) return
        Diag.log(
            "queue",
            "dewidebug put in order on $queueName: cancelled ($why) with ${ids.size} numbered, the queue is unchanged",
        )
        state.value = null
    }

    fun finish(): List<String> = ids.also { state.value = null }

    internal fun retainOnly(present: Set<String>) {
        val kept = ids.filter { it in present }
        if (kept.size == ids.size) return
        Diag.log(
            "queue",
            "dewidebug put in order on $queueName: ${ids.size - kept.size} numbered item(s) left the queue, " +
                "${kept.size} remain numbered",
        )
        state.value = kept
    }
}

@Composable
fun rememberOrderPicks(queueName: String): OrderPicks {
    val state = rememberSaveable(
        queueName,
        saver = listSaver<MutableState<List<String>?>, String>(
            save = { held -> held.value?.let { listOf(SAVED_ACTIVE) + it }.orEmpty() },
            restore = { saved -> mutableStateOf(if (saved.isEmpty()) null else saved.drop(1)) },
        ),
    ) { mutableStateOf<List<String>?>(null) }
    val picks = remember(queueName, state) { OrderPicks(queueName, state) }
    DisposableEffect(picks) {
        onDispose { picks.cancel("the queue left the screen") }
    }
    return picks
}

@Composable
internal fun PutInOrderButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.testTag(PUT_IN_ORDER_TAG)) {
        Icon(Icons.Filled.FormatListNumbered, contentDescription = stringResource(R.string.queue_put_in_order))
    }
}

@Composable
internal fun PutInOrderBar(picks: OrderPicks, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val latest by rememberUpdatedState(picks)
    BackHandler(enabled = picks.active) { latest.cancel("back") }
    Surface(
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        modifier = modifier.fillMaxWidth().testTag(PUT_IN_ORDER_BAR_TAG),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                pluralStringResource(R.plurals.queue_in_order_count, picks.ids.size, picks.ids.size),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag(PUT_IN_ORDER_COUNT_TAG),
            )
            Text(
                stringResource(R.string.queue_in_order_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onDone,
                    enabled = picks.ids.isNotEmpty(),
                    modifier = Modifier.testTag(PUT_IN_ORDER_DONE_TAG),
                ) { Text(stringResource(R.string.done)) }
                TextButton(
                    onClick = { picks.clear() },
                    enabled = picks.ids.isNotEmpty(),
                    modifier = Modifier.testTag(PUT_IN_ORDER_CLEAR_TAG),
                ) { Text(stringResource(R.string.queue_in_order_clear)) }
                TextButton(
                    onClick = { picks.cancel("the Cancel button") },
                    modifier = Modifier.testTag(PUT_IN_ORDER_CANCEL_TAG),
                ) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

@Composable
internal fun BoxScope.OrderBadge(number: Int) {
    OrderNumberCircle(number, filled = true, Modifier.align(Alignment.Center).testTag(orderBadgeTag(number)))
}

@Composable
internal fun OrderNumberCircle(number: Int, filled: Boolean, modifier: Modifier = Modifier) {
    val colours = MaterialTheme.colorScheme
    val circle = if (filled) {
        Modifier.background(colours.primary, CircleShape)
    } else {
        Modifier.background(colours.surface, CircleShape).border(ORDER_RING, colours.primary, CircleShape)
    }
    Box(contentAlignment = Alignment.Center, modifier = modifier.size(ORDER_BADGE_SIZE).then(circle)) {
        Text(
            number.toString(),
            style = MaterialTheme.typography.titleLarge,
            color = if (filled) colours.onPrimary else colours.primary,
        )
    }
}

fun orderBadgeTag(number: Int) = "queue-order-badge-$number"

const val PUT_IN_ORDER_TAG = "queue-put-in-order"
const val PUT_IN_ORDER_BAR_TAG = "queue-put-in-order-bar"
const val PUT_IN_ORDER_COUNT_TAG = "queue-put-in-order-count"
const val PUT_IN_ORDER_DONE_TAG = "queue-put-in-order-done"
const val PUT_IN_ORDER_CLEAR_TAG = "queue-put-in-order-clear"
const val PUT_IN_ORDER_CANCEL_TAG = "queue-put-in-order-cancel"
private const val SAVED_ACTIVE = "numbering"
private val ORDER_BADGE_SIZE = 44.dp
private val ORDER_RING = 2.dp
