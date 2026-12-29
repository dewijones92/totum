package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.withArtworkFrom
import com.dewijones92.totum.queue.PHONE_QUEUE
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.common.HeaderScrollHost
import com.dewijones92.totum.ui.common.LocalSourceArtwork
import com.dewijones92.totum.ui.common.MediaThumbnail
import com.dewijones92.totum.ui.common.PageBackHandler
import com.dewijones92.totum.ui.common.RearrangeList
import com.dewijones92.totum.ui.common.RearrangeLook
import com.dewijones92.totum.ui.common.Rearrangement
import com.dewijones92.totum.ui.common.accessible
import com.dewijones92.totum.ui.common.face
import com.dewijones92.totum.ui.common.lettersAreLarge
import com.dewijones92.totum.ui.common.makerFact

/** Whether the Refine page lies over the shell: it is open on the queue that the Queue tab shows. */
@Composable
internal fun refinesTheOrder(container: AppContainer): Boolean {
    val device by container.targets.selected.collectAsStateWithLifecycle()
    return container.orderPicks.on(device ?: PHONE_QUEUE).refining
}

/** The numbered rows of the queue the Queue tab shows, over the whole shell: the bar's "Refine" opens it (ADR 233). */
@Composable
internal fun RefineOrderOverlay(container: AppContainer) {
    if (!refinesTheOrder(container)) return
    val device = container.targets.selected.collectAsStateWithLifecycle().value
    HeaderScrollHost("refine the order") {
        if (device == null) {
            RefineOrder(container, rememberPhoneSurface(container))
        } else {
            WithDeviceQueue(container, device) { RefineOrder(container, it) }
        }
    }
}

@Composable
private fun RefineOrder(container: AppContainer, surface: QueueSurface) {
    val changes = rememberQueueChanges(surface.queue)
    val picks = container.orderPicks.on(surface.queue.name)
    PageBackHandler { picks.closeRefine("back") }
    RefineOrderPage(picks, surface.snapshot.entries, onDone = { changes.putInOrder(picks) })
}

@Composable
internal fun RefineOrderPage(picks: OrderPicks, entries: List<QueueEntry>, onDone: () -> Unit) {
    val byId = remember(entries) { entries.associateBy { it.item.item.id.value } }
    Surface(Modifier.fillMaxSize().testTag(REFINE_ORDER_TAG)) {
        Column(Modifier.safeDrawingPadding()) {
            BackHeader(
                title = stringResource(R.string.queue_refine_title, picks.ids.size),
                onBack = { picks.closeRefine("the arrow") },
            ) {
                TextButton(
                    onClick = onDone,
                    enabled = picks.ids.isNotEmpty(),
                    modifier = Modifier.testTag(REFINE_ORDER_DONE_TAG),
                ) { Text(stringResource(R.string.done)) }
            }
            RearrangeList(
                order = rearrangementOf(picks, byId),
                look = REFINE_LOOK,
                modifier = Modifier.weight(1f),
                top = { RefineHint(enough = picks.ids.size > 1) },
            ) { entry -> NumberedRow(picks, entry) }
        }
    }
}

@Composable
private fun RefineHint(enough: Boolean) {
    Text(
        text = stringResource(if (enough) R.string.queue_refine_hint else R.string.queue_refine_too_few),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag(REFINE_ORDER_HINT_TAG),
    )
}

/** The order of [picks] and nothing beside it: every change goes back through its `place` and `toggle`. */
@Composable
private fun rearrangementOf(picks: OrderPicks, byId: Map<String, QueueEntry>): Rearrangement<QueueEntry> {
    val words = RefineWords(
        toTop = stringResource(R.string.queue_refine_to_top),
        toEnd = stringResource(R.string.queue_refine_to_end),
        takeAway = stringResource(R.string.queue_refine_take_away),
    )
    val resources = LocalResources.current
    var pickedUpAt by remember(picks) { mutableStateOf<Int?>(null) }
    return Rearrangement(
        rows = picks.ids.mapNotNull(byId::get),
        keyOf = { it.item.item.id.value },
        keysNow = { picks.ids.filter(byId::containsKey) },
        move = { id, toPlaceOf, dragging ->
            picks.numberOf(toPlaceOf)?.let { picks.place(id, it, dragging) }
        },
        onPickedUp = { pickedUpAt = picks.numberOf(it) },
        onDropped = { picks.dropped(it, pickedUpAt) },
        spoken = { entry ->
            val number = picks.numberOf(entry.item.item.id.value)
            number?.let { resources.getString(R.string.queue_refine_number_spoken, it) }.orEmpty()
        },
        moreActions = { picks.actionsOf(it.item.item.id.value, words) },
    )
}

private class RefineWords(val toTop: String, val toEnd: String, val takeAway: String)

private fun OrderPicks.actionsOf(id: String, words: RefineWords): List<CustomAccessibilityAction> = listOfNotNull(
    accessible(words.toTop) { place(id, 1) }.takeIf { ids.firstOrNull() != id },
    accessible(words.toEnd) { place(id, ids.size) }.takeIf { ids.lastOrNull() != id },
    accessible(words.takeAway) { toggle(id) },
)

@Composable
private fun RowScope.NumberedRow(picks: OrderPicks, entry: QueueEntry) {
    val item = entry.item.item
    val id = item.id.value
    val number = picks.numberOf(id) ?: return
    val face = item.face()
    val choice = picks.numberChoiceFor(id, "number $number of the Refine page")
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .widthIn(min = TOUCH_WIDTH)
            .heightIn(min = TOUCH_HEIGHT)
            .testTag(refineNumberTag(id))
            .clickable(onClickLabel = choice?.label, role = Role.Button) { choice?.ask?.invoke() },
    ) { OrderNumberCircle(number, filled = true, small = true) }
    // The largest letters need its width for the title.
    if (!lettersAreLarge()) {
        MediaThumbnail(
            url = item.withArtworkFrom(LocalSourceArtwork.current).thumbnailUrl,
            contentDescription = null,
            modifier = Modifier.size(ART_SIZE).testTag(refineArtTag(id)),
            blurred = face.blurThumbnail,
        )
    }
    Column(Modifier.weight(1f)) {
        Text(face.title, style = MaterialTheme.typography.bodySmall)
        makerFact(item, entry.item.pillar)?.let { maker ->
            Text(
                maker,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val takeAway = stringResource(R.string.queue_refine_take_away)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(TOUCH_WIDTH, TOUCH_HEIGHT)
            .testTag(refineTakeAwayTag(id))
            .semantics { contentDescription = takeAway }
            .clickable(role = Role.Button) { picks.toggle(id) },
    ) {
        Icon(
            Icons.Filled.Close,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(CROSS_SIZE),
        )
    }
}

const val REFINE_ORDER_TAG = "queue-refine"
const val REFINE_ORDER_DONE_TAG = "queue-refine-done"
const val REFINE_ORDER_HINT_TAG = "queue-refine-hint"
const val REFINE_ORDER_LIST_TAG = "queue-refine-list"

fun refineRowTag(id: String) = "queue-refine-row:$id"
fun refineGripTag(id: String) = "queue-refine-grip:$id"
fun refineNumberTag(id: String) = "queue-refine-number:$id"
fun refineArtTag(id: String) = "queue-refine-art:$id"
fun refineTakeAwayTag(id: String) = "queue-refine-take-away:$id"

private val REFINE_LOOK = RearrangeLook(
    diagTag = "queue",
    listTag = REFINE_ORDER_LIST_TAG,
    rowTag = ::refineRowTag,
    gripTag = ::refineGripTag,
    padding = PaddingValues(start = 4.dp, end = 0.dp, top = 2.dp, bottom = 2.dp),
    spacing = 4.dp,
    heldByTheRow = true,
)
private val TOUCH_WIDTH = 40.dp
private val TOUCH_HEIGHT = 48.dp
private val ART_SIZE = 40.dp
private val CROSS_SIZE = 18.dp
