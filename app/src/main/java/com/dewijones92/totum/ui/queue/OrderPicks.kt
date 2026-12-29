package com.dewijones92.totum.ui.queue

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ui.common.LocalAnimationsHidden
import com.dewijones92.totum.ui.common.lettersAreLarge
import kotlin.math.abs

/**
 * The numbers of every queue, one [OrderPicks] each. The app holds them and not the page, so another tab, the player or
 * the app in the background leaves them as they were, until the process ends (ADR 233).
 */
class OrderPicksOfQueues {
    private val held = mutableMapOf<String, OrderPicks>()

    fun on(queueName: String): OrderPicks = held.getOrPut(queueName) { OrderPicks(queueName, mutableStateOf(null)) }

    fun closeRefine(why: String) = held.values.forEach { it.closeRefine(why) }
}

@Stable
class OrderPicks internal constructor(val queueName: String, private val state: MutableState<List<String>?>) {
    val active: Boolean get() = state.value != null

    val ids: List<String> get() = state.value.orEmpty()

    /** Whether the page that shows only the numbered rows lies over this queue. */
    var refining: Boolean by mutableStateOf(false)
        private set

    fun numberOf(id: String): Int? = ids.indexOf(id).takeIf { it >= 0 }?.plus(1)

    fun begin(first: List<String>, why: String) {
        refining = false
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

    /** A step of a drag says nothing: there are many, and [dropped] says where it ended. */
    fun place(id: String, number: Int, dragging: Boolean = false) {
        fun say(what: String) {
            if (!dragging) Diag.log("queue", "dewidebug put in order on $queueName: $id $what")
        }
        if (!active) return say("asked for number $number while not numbering, ignored")
        val before = ids
        val from = numberOf(id)
        val allowed = choices(id)
        val to = number.coerceIn(allowed)
        if (to != number) {
            val range = "${allowed.first}..${allowed.last}"
            say("asked for number $number, outside $range, so it takes $to")
        }
        if (from == to) return say("is already number $to, nothing moved [numbered=${before.size}]")
        state.value = (before - id).toMutableList().apply { add(to - 1, id) }
        val moved = if (from == null) before.size - to + 1 else abs(from - to)
        val had = from?.let { "number $it" } ?: "no number"
        say("chose number $to (had $had), $moved other row(s) moved [numbered=${ids.size}]")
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
        end()
    }

    fun finish(): List<String> = ids.also { end() }

    private fun end() {
        refining = false
        state.value = null
    }

    fun refine() {
        Diag.log("queue", "dewidebug put in order on $queueName: Refine opened with ${ids.size} numbered: $ids")
        refining = true
    }

    fun closeRefine(why: String) {
        if (!refining) return
        Diag.log("queue", "dewidebug put in order on $queueName: Refine closed ($why), the order is kept: $ids")
        refining = false
    }

    internal fun retainOnly(present: Set<String>) {
        if (present.isEmpty()) return cancel("the queue has nothing left")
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

/** The numbers of [surface]'s queue, as they were left. A row that has left the queue since then loses its number. */
@Composable
internal fun rememberOrderPicks(held: OrderPicksOfQueues, surface: QueueSurface): OrderPicks {
    val picks = remember(held, surface.queue.name) { held.on(surface.queue.name) }
    val entries = surface.snapshot.entries
    LaunchedEffect(picks, entries, picks.active, surface.known) {
        if (picks.active && surface.known) picks.retainOnly(entries.mapTo(HashSet()) { it.item.item.id.value })
    }
    DisposableEffect(picks) {
        picks.sayIfActive("the queue is on the screen again")
        onDispose {
            picks.closeRefine("the queue left the screen")
            picks.sayIfActive("the queue left the screen, its numbers are kept")
        }
    }
    return picks
}

/** One line for a whole drag of [id], which had number [from] when it was picked up. */
internal fun OrderPicks.dropped(id: String, from: Int?) {
    val moved = "$id dragged from number $from to ${numberOf(id)}"
    Diag.log("queue", "dewidebug put in order on $queueName: $moved [numbered=${ids.size}]")
}

private fun OrderPicks.sayIfActive(what: String) {
    if (active) Diag.log("queue", "dewidebug put in order on $queueName: $what [numbered=${ids.size}]")
}

/** On a [low] page the count stands beside the buttons and there is no hint: the rows need that room more. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PutInOrderBar(picks: OrderPicks, low: Boolean, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val latest by rememberUpdatedState(picks)
    // After picture-in-picture this is composed last, so Back would come here first with the player still over it.
    BackHandler(enabled = picks.active && !LocalAnimationsHidden.current) { latest.cancel("back") }
    Surface(
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        modifier = modifier.fillMaxWidth().testTag(PUT_IN_ORDER_BAR_TAG),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = if (low) 0.dp else 8.dp)) {
            if (!low) OrderCount(picks)
            hintFor(picks).takeUnless { low }?.let { hint ->
                Text(
                    stringResource(hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (low) OrderCount(picks)
                TextButton(
                    onClick = onDone,
                    enabled = picks.ids.isNotEmpty(),
                    modifier = Modifier.testTag(PUT_IN_ORDER_DONE_TAG),
                ) { Text(stringResource(R.string.done)) }
                TextButton(
                    onClick = { picks.refine() },
                    enabled = picks.ids.size > 1,
                    modifier = Modifier.testTag(PUT_IN_ORDER_REFINE_TAG),
                ) { Text(stringResource(R.string.queue_in_order_refine)) }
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
private fun OrderCount(picks: OrderPicks) = Text(
    pluralStringResource(R.plurals.queue_in_order_count, picks.ids.size, picks.ids.size),
    style = MaterialTheme.typography.titleMedium,
    modifier = Modifier.testTag(PUT_IN_ORDER_COUNT_TAG),
)

/** Large letters would leave no room for the rows, so there it is short, and gone once a row has its number. */
@Composable
private fun hintFor(picks: OrderPicks): Int? = when {
    !lettersAreLarge() -> R.string.queue_in_order_hint
    picks.ids.isEmpty() -> R.string.queue_in_order_hint_short
    else -> null
}

@Composable
internal fun BoxScope.OrderBadge(number: Int) {
    OrderNumberCircle(number, filled = true, Modifier.align(Alignment.Center).testTag(orderBadgeTag(number)))
}

/** A [small] one grows with its number, for a list where the rows are small too. */
@Composable
internal fun OrderNumberCircle(number: Int, filled: Boolean, modifier: Modifier = Modifier, small: Boolean = false) {
    val colours = MaterialTheme.colorScheme
    val circle = if (filled) {
        Modifier.background(colours.primary, CircleShape)
    } else {
        Modifier.background(colours.surface, CircleShape).border(ORDER_RING, colours.primary, CircleShape)
    }
    val size = if (small) Modifier.sizeIn(ORDER_BADGE_SMALL, ORDER_BADGE_SMALL) else Modifier.size(ORDER_BADGE_SIZE)
    Box(contentAlignment = Alignment.Center, modifier = modifier.then(size).then(circle)) {
        Text(
            number.toString(),
            style = if (small) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleLarge,
            softWrap = false,
            modifier = if (small) Modifier.padding(horizontal = 4.dp) else Modifier,
            color = if (filled) colours.onPrimary else colours.primary,
        )
    }
}

fun orderBadgeTag(number: Int) = "queue-order-badge-$number"

const val PUT_IN_ORDER_TAG = "queue-put-in-order"
const val PUT_IN_ORDER_BAR_TAG = "queue-put-in-order-bar"
const val PUT_IN_ORDER_COUNT_TAG = "queue-put-in-order-count"
const val PUT_IN_ORDER_DONE_TAG = "queue-put-in-order-done"
const val PUT_IN_ORDER_REFINE_TAG = "queue-put-in-order-refine"
const val PUT_IN_ORDER_CLEAR_TAG = "queue-put-in-order-clear"
const val PUT_IN_ORDER_CANCEL_TAG = "queue-put-in-order-cancel"
private val ORDER_BADGE_SIZE = 44.dp
private val ORDER_BADGE_SMALL = 32.dp
private val ORDER_RING = 2.dp
