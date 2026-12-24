package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayState

/**
 * What a row says under an item's title, for a card or a picker with no room for the whole row: who made
 * it, whether it is on the phone or the Pi and in what form, whether it is played, and where it plays.
 * Every line is the row's own, so a card can never say it in other words.
 */
@Composable
internal fun ItemCardFacts(item: MediaItem, pillar: MediaKind, playState: PlayState = playStateOf(item.id)) {
    makerFact(item, pillar)?.let { FactLines(listOf(it), followMark = null) }
    MediaItemStatus(shownAs(item, pillar), playState, downloadStateOf(item.id), StatusRowSpacing, homeJobOf(item.id))
    DeviceMarkBadge(item.id, Modifier.padding(top = 4.dp))
}
