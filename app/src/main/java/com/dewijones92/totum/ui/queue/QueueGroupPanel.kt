package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.translate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.ui.common.ROW_CARD_MARGIN_H
import com.dewijones92.totum.ui.common.ROW_CARD_MARGIN_V

@Composable
internal fun Modifier.groupPanel(place: GroupPlace?, side: Dp = PANEL_SIDE): Modifier {
    if (place == null) return this
    val scheme = MaterialTheme.colorScheme
    val tint = if (place.holdsPlaying) scheme.primaryContainer else scheme.surfaceContainerHigh
    val bar = if (place.holdsPlaying) scheme.primary else scheme.outline
    return clip(panelShape(place, side)).drawBehind {
        drawRect(tint)
        val width = PANEL_BAR.toPx()
        val start = side.toPx()
        val left = if (layoutDirection == LayoutDirection.Ltr) start else size.width - start - width
        drawRect(bar, Offset(left, 0f), Size(width, size.height))
    }
}

internal fun panelShape(place: GroupPlace, side: Dp = PANEL_SIDE): Shape {
    val top = if (place.first) PANEL_CORNER else 0.dp
    val bottom = if (place.last) PANEL_CORNER else 0.dp
    return InsetShape(
        RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
        side = side,
        top = if (place.heading) PANEL_GAP else 0.dp,
    )
}

@Composable
internal fun Modifier.cardOnPanel(place: GroupPlace?): Modifier = if (place == null) {
    this
} else {
    background(
        MaterialTheme.colorScheme.surface,
        InsetShape(MaterialTheme.shapes.large, ROW_CARD_MARGIN_H, ROW_CARD_MARGIN_V, ROW_CARD_MARGIN_V),
    )
}

@Composable
internal fun Modifier.saysItsGroup(title: String?): Modifier {
    if (title == null) return this
    val words = stringResource(R.string.queue_row_in_group_spoken, title)
    return semantics { stateDescription = words }
}

@Composable
internal fun List<String>.namingTheGroup(entry: QueueEntry, place: GroupPlace?): List<String> {
    val group = entry.group?.takeIf { place == null } ?: return this
    return this + stringResource(R.string.queue_row_in_group, group.title)
}

@Composable
internal fun GroupPanelHeading(title: String, place: GroupPlace, side: Dp = PANEL_SIDE, dot: Color? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .groupPanel(place, side)
            .padding(start = 16.dp, end = 16.dp, top = PANEL_GAP + 8.dp, bottom = 4.dp),
    ) {
        dot?.let { Box(Modifier.padding(end = 8.dp).size(HEADING_DOT).background(it, CircleShape)) }
        Text(
            text = if (place.holdsPlaying) stringResource(R.string.queue_group_title_playing, title) else title,
            style = MaterialTheme.typography.titleSmall,
            color = groupInk(place.holdsPlaying),
        )
    }
}

@Composable
internal fun LogGroupPanels(layout: QueueLayout, dragging: Boolean) {
    if (dragging) return
    val words = panelsInWords(layout.places.values, layout.hidden)
    LaunchedEffect(words) { Diag.log("queue", "dewidebug the queue draws $words") }
}

private data class InsetShape(
    val inner: Shape,
    val side: Dp,
    val top: Dp = 0.dp,
    val bottom: Dp = 0.dp,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val inset = with(density) { Offset(side.toPx(), top.toPx()) }
        val below = with(density) { bottom.toPx() }
        val room = Size(
            (size.width - inset.x * 2).coerceAtLeast(0f),
            (size.height - inset.y - below).coerceAtLeast(0f),
        )
        return when (val outline = inner.createOutline(room, layoutDirection, density)) {
            is Outline.Rectangle -> Outline.Rectangle(outline.rect.translate(inset))
            is Outline.Rounded -> Outline.Rounded(outline.roundRect.translate(inset))
            is Outline.Generic -> Outline.Generic(Path().apply { addPath(outline.path, inset) })
        }
    }
}

internal val PANEL_GAP = 8.dp
private val PANEL_SIDE = 4.dp
private val PANEL_BAR = 4.dp
private val PANEL_CORNER = 24.dp
private val HEADING_DOT = 10.dp
