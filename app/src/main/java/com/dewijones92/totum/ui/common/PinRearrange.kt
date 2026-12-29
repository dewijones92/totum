package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.pins.PinStore
import com.dewijones92.totum.pins.titleThrough

const val PIN_REARRANGE_BUTTON_TAG: String = "pin-rearrange"
const val PIN_REARRANGE_LIST_TAG: String = "pin-rearrange-list"

fun pinRearrangeRowTag(key: String): String = "pin-rearrange-row:$key"
fun pinRearrangeGripTag(key: String): String = "pin-rearrange-grip:$key"

/** Hosts the Rearrange sheet once for the whole app, and returns what opens it. */
@Composable
internal fun rememberPinRearranging(store: PinStore): (String) -> Unit {
    var open by rememberSaveable { mutableStateOf(false) }
    if (open) {
        RearrangePinsSheet(store) {
            Diag.log("pin", "closed Rearrange; order, front first: ${store.pins.value.asReversed().map { it.key }}")
            open = false
        }
    }
    return { from ->
        Diag.log("pin", "opened Rearrange from the $from with ${store.pins.value.size} pins")
        open = true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RearrangePinsSheet(store: PinStore, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        RearrangePins(store)
    }
}

/** The pins as a list, front of the row at the top. Every move is kept as it is made, so there is no Save. */
@Composable
internal fun RearrangePins(store: PinStore, modifier: Modifier = Modifier) {
    val pins by store.pins.collectAsStateWithLifecycle()
    val frontFirst = remember(pins) { pins.asReversed() }
    Column(modifier) {
        Text(
            text = stringResource(R.string.pin_rearrange),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Text(
            text = stringResource(R.string.pin_rearrange_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        RearrangeList(
            order = Rearrangement(
                rows = frontFirst,
                keyOf = { it.key },
                keysNow = { store.pins.value.asReversed().map { it.key } },
                move = { key, toPlaceOf, _ -> store.move(key, toPlaceOf) },
                onPickedUp = { Diag.log("pin", "drag picked up $it") },
                onDropped = { Diag.log("pin", "drag released $it") },
            ),
            look = PIN_LOOK,
            modifier = Modifier.weight(1f, fill = false),
        ) { pin -> PinToRearrange(pin) }
    }
}

@Composable
private fun RowScope.PinToRearrange(pin: Pin) {
    val item = remember(pin) { (pin as? Pin.Item)?.playable()?.item }
    MediaThumbnail(
        url = pin.artUrl?.let(HttpUrl::parse),
        contentDescription = null,
        modifier = Modifier.size(ART_SIZE),
        blurred = item?.face()?.blurThumbnail == true,
    )
    Column(Modifier.weight(1f)) {
        Text(text = pin.titleThrough(LocalItemShield.current), style = MaterialTheme.typography.titleSmall)
        Text(
            text = stringResource(pin.kindWords()),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PinFacts(pin, ShownOn.PICKER, kindInWords = true)
    }
}

private val PIN_LOOK = RearrangeLook(
    diagTag = "pin",
    listTag = PIN_REARRANGE_LIST_TAG,
    rowTag = ::pinRearrangeRowTag,
    gripTag = ::pinRearrangeGripTag,
    padding = PaddingValues(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    spacing = 12.dp,
)
private val ART_SIZE = 48.dp
