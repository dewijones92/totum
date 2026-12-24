package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.isJellyfinFilm

/**
 * What a row says under an item's title, for a card or a picker with no room for the whole row: who made
 * it, where it is kept and in what form, whether it is played, and where it plays.
 * Every line is the row's own, so a card can never say it in other words.
 */
@Composable
internal fun ItemCardFacts(
    item: MediaItem,
    pillar: MediaKind,
    shownOn: ShownOn,
    playState: PlayState = playStateOf(item.id),
    kindInWords: Boolean = false,
    moreLines: List<String> = emptyList(),
) {
    FactLines(listOfNotNull(makerFact(item, pillar) ?: filmYearFact(item)) + moreLines, followMark = null)
    MediaItemStatus(item, pillar, playState, downloadStateOf(item.id), shownOn, StatusRowSpacing, kindInWords)
    DeviceMarkBadge(item.id, Modifier.padding(top = 4.dp))
}

private fun filmYearFact(item: MediaItem): String? =
    item.publishedText?.takeIf { item.isJellyfinFilm && it.isNotBlank() }?.let { "${FactEmoji.PUBLISHED} $it" }
