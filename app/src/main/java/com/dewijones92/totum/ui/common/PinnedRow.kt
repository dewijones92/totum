package com.dewijones92.totum.ui.common

import android.content.res.Resources
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.pins.PinAction
import com.dewijones92.totum.pins.PinHolding
import com.dewijones92.totum.pins.PinHoldings
import com.dewijones92.totum.pins.PinOutcome
import com.dewijones92.totum.pins.RecentActions
import com.dewijones92.totum.pins.pinMenuFor
import com.dewijones92.totum.pins.titleThrough

const val RECENTLY_TAG = "recently-row"

internal val LocalRecent = staticCompositionLocalOf<RecentActions?> { null }

internal val LocalPinHoldings = staticCompositionLocalOf<PinHoldings?> { null }

internal fun LazyListScope.recentlySection() {
    item(key = "recently") {
        val recent = LocalRecent.current ?: return@item
        val pins = LocalPins.current ?: return@item
        val shown by recent.recent.collectAsStateWithLifecycle()
        if (shown.isEmpty()) return@item
        Column(Modifier.testTag(RECENTLY_TAG)) {
            Text(
                text = stringResource(R.string.recently_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(shown, key = { "recent:" + it.key }) { pin -> PinCard(pin, pins, inRecent = true) }
            }
        }
    }
}

internal fun LazyListScope.pinnedSection() {
    item(key = "pinned") {
        val pins = LocalPins.current ?: return@item
        if (pins.pinned.isEmpty()) return@item
        Column {
            PinnedHeader(pins)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(pins.pinned.asReversed(), key = { it.key }) { pin -> PinCard(pin, pins, inRecent = false) }
            }
        }
    }
}

@Composable
private fun PinnedHeader(pins: PinActions) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
    ) {
        Text(
            text = stringResource(R.string.pinned_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        if (pins.pinned.size > 1) {
            TextButton(
                onClick = { pins.rearrange("Pinned row") },
                modifier = Modifier.testTag(PIN_REARRANGE_BUTTON_TAG),
            ) { Text(stringResource(R.string.pin_rearrange_short)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinCard(pin: Pin, pins: PinActions, inRecent: Boolean) {
    var menu by remember { mutableStateOf(false) }
    Box {
        val shownTitle = pin.titleThrough(LocalItemShield.current)
        val item = remember(pin) { (pin as? Pin.Item)?.playable()?.item }
        val playState = item?.let { playStateOf(it.id) } ?: PlayState.Unplayed
        val width = cardWidth()
        Column(
            modifier = Modifier
                .width(width)
                .combinedClickable(onClick = { pins.play(pin) }, onLongClick = {
                    Diag.log("pin", "long-pressed ${pin.key} (inRecent=$inRecent)")
                    menu = true
                })
                .padding(vertical = 4.dp)
                .testTag(pinCardTag(pin.key)),
        ) {
            if (item != null) {
                val size = DpSize(width, width)
                ArtworkWithProgress(item, item.rowFace(), playState, size, roomForProgress = true)
            } else {
                MediaThumbnail(pin.artUrl?.let(HttpUrl::parse), shownTitle, Modifier.size(width))
                Spacer(Modifier.height(PLAY_PROGRESS_ROOM))
            }
            Text(
                text = shownTitle,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp).alpha(playedTitleAlpha(playState)),
            )
            Text(
                text = stringResource(pin.kindWords()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PinCardFacts(pin)
        }
        if (menu) PinMenu(pin, pins, inRecent) { menu = false }
    }
}

/** Wider for someone who reads in large letters, so a word is not cut into pieces to fit. */
@Composable
private fun cardWidth(): Dp = CARD_WIDTH * LocalDensity.current.fontScale.coerceIn(1f, WIDEST_CARD)

/** What is known about [pin] here and now: an item says what its row says, a show or an album what it holds. */
@Composable
internal fun PinCardFacts(pin: Pin) {
    val playable = remember(pin) { (pin as? Pin.Item)?.playable() }
    if (playable != null) {
        ItemCardFacts(playable.item, playable.pillar)
        return
    }
    val holdings = LocalPinHoldings.current ?: return
    val changing = remember(holdings, pin) { holdings.of(pin) } ?: return
    val holding by changing.collectAsStateWithLifecycle(null)
    holding?.let { FactLines(it.words(LocalResources.current), followMark = null) }
}

internal fun PinHolding.words(resources: Resources): List<String> = when (this) {
    is PinHolding.Whole -> listOf(
        offlineText(resources, offline),
        if (unplayed == 0) {
            resources.getString(R.string.pin_all_played)
        } else {
            resources.getQuantityString(R.plurals.pin_unplayed, unplayed, unplayed)
        },
    )
    is PinHolding.OnlyHere -> listOf(resources.getQuantityString(R.plurals.pin_songs_here, songs, songs))
}

@Composable
internal fun PinMenu(pin: Pin, pins: PinActions, inRecent: Boolean, onDismiss: () -> Unit) {
    val song = (pin as? Pin.Item)?.playable()?.item
    if (song != null) {
        ItemActionSheet(song, onDismiss = onDismiss)
        return
    }
    val openPage = LocalOpenMusicPage.current
    val openSource = LocalOpenSource.current
    val handle: (PinOutcome) -> Unit = { outcome ->
        when (outcome) {
            is PinOutcome.Open -> openPage?.invoke(outcome.page)
            is PinOutcome.OpenSource -> openSource?.invoke(outcome.source)
            is PinOutcome.Done, is PinOutcome.Failed -> Unit
        }
    }
    DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
        pinMenuFor(pin, inRecent, pins.canRearrange(pin.key)).forEach { action ->
            DropdownMenuItem(
                text = { Text(stringResource(pinActionLabel(action, pins.isPinned(pin.key)))) },
                onClick = {
                    onDismiss()
                    pins.run(pin, action, handle)
                },
                modifier = Modifier.testTag(PIN_MENU_TAG + action.name),
            )
        }
    }
}

private fun pinActionLabel(action: PinAction, pinned: Boolean): Int =
    if (action == PinAction.TOGGLE_PIN && pinned) R.string.pin_unpin else action.label

fun pinCardTag(key: String): String = "pin-card:$key"
const val PIN_MENU_TAG = "pin-menu:"

private val CARD_WIDTH = 112.dp
private const val WIDEST_CARD = 1.6f
