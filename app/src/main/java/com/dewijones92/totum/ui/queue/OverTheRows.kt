package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration

/** A heading that stays at the top may take a quarter of the list. A taller one is shown in its short form there. */
internal fun fillsThePage(headingPx: Int, listPx: Int): Boolean = headingPx * QUARTERS > listPx

/**
 * What a heading needs to lie over the rows that scroll under it (ADR 325): the page's own colour behind its round
 * corners, no touch let through to a row nobody can see, and a [content] that is told when it has to be short.
 */
@Composable
internal fun OverTheRows(
    place: QueuePlace,
    pinned: Boolean,
    lifted: Boolean = false,
    content: @Composable (short: Boolean) -> Unit,
) {
    val configuration = LocalConfiguration.current
    val wholePx = remember(configuration) { mutableIntStateOf(0) }
    val tooTall by remember(place, wholePx) {
        derivedStateOf { fillsThePage(wholePx.intValue, place.list.layoutInfo.viewportSize.height) }
    }
    val short = pinned && tooTall
    val behind = if (lifted) Modifier else Modifier.background(MaterialTheme.colorScheme.background)
    Box(behind.pointerInput(Unit) {}.onSizeChanged { if (!short) wholePx.intValue = it.height }) { content(short) }
}

private const val QUARTERS = 4
