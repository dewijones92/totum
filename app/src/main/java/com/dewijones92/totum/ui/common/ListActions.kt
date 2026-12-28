package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import kotlin.math.roundToInt

/**
 * Keeps the actions of a whole list within reach, however deep you are in it (ADR 326).
 *
 * They are an ordinary item of the list, in the place they always had, and they scroll away like one. After that a
 * small scroll up brings them back, over the rows at the top of the list, together with the page's own header
 * ([HeaderScroll], ADR 198), and scrolling down takes them away again.
 *
 * Where headers stay fixed (TalkBack, or animations off) nothing may slide, so there they are only the item.
 */
@Stable
internal class ActionsInReach(
    private val header: HeaderScroll?,
    private val firstItem: () -> Int,
    private val firstOffset: () -> Int,
    private val listHeight: () -> Int,
) {
    val comeBack: Boolean get() = header?.fixed == false

    /** How much of the item at [index] the list itself has scrolled off the top. */
    fun goneBy(index: Int, height: Int): Int = scrolledOff(index, height, firstItem(), firstOffset())

    /** How far above the top of the list the actions are drawn. */
    fun above(index: Int, height: Int): Int {
        val hidden = if (header == null || leavesNoRoom(height, listHeight())) 1f else header.hidden
        return (goneBy(index, height) * hidden).roundToInt()
    }

    @Composable
    fun Register(height: () -> Int) {
        DisposableEffect(this) {
            header?.registerOverTheRows(this@ActionsInReach, height)
            onDispose { header?.unregisterOverTheRows(this@ActionsInReach) }
        }
    }
}

internal fun scrolledOff(index: Int, height: Int, firstItem: Int, firstOffset: Int): Int = when {
    firstItem < index -> 0
    firstItem == index -> firstOffset.coerceIn(0, height)
    else -> height
}

/** Actions so tall that hardly a row would show beside them scroll away with the list, as they always did. */
internal fun leavesNoRoom(actionsPx: Int, listPx: Int): Boolean = actionsPx * ROOM_OF > listPx * ROOM_TAKEN

@Composable
internal fun rememberActionsInReach(list: LazyListState): ActionsInReach {
    val header = LocalHeaderScroll.current
    return remember(header, list) {
        ActionsInReach(
            header,
            { list.firstVisibleItemIndex },
            { list.firstVisibleItemScrollOffset },
            { list.layoutInfo.viewportSize.height },
        )
    }
}

@Composable
internal fun rememberActionsInReach(grid: LazyGridState): ActionsInReach {
    val header = LocalHeaderScroll.current
    return remember(header, grid) {
        ActionsInReach(
            header,
            { grid.firstVisibleItemIndex },
            { grid.firstVisibleItemScrollOffset },
            { grid.layoutInfo.viewportSize.height },
        )
    }
}

/**
 * The actions of the whole list. A list has one such item, and [reach] is null where nothing can bring it back.
 * [behind] is the colour of the page, where it is not the background.
 */
internal fun LazyListScope.listActions(
    reach: ActionsInReach?,
    behind: Color? = null,
    content: @Composable () -> Unit,
) {
    if (reach?.comeBack == true) {
        stickyHeader(key = LIST_ACTIONS_TAG) { index -> OverTheRows(reach, index, behind, content) }
    } else {
        item(key = LIST_ACTIONS_TAG) { TheActions(content = content) }
    }
}

internal fun LazyGridScope.listActions(reach: ActionsInReach, content: @Composable () -> Unit) {
    if (reach.comeBack) {
        stickyHeader(key = LIST_ACTIONS_TAG) { index -> OverTheRows(reach, index, null, content) }
    } else {
        item(key = LIST_ACTIONS_TAG, span = { GridItemSpan(maxLineSpan) }) { TheActions(content = content) }
    }
}

@Composable
private fun TheActions(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().testTag(LIST_ACTIONS_TAG)) { content() }
}

@Composable
private fun OverTheRows(reach: ActionsInReach, index: Int, behind: Color?, content: @Composable () -> Unit) {
    val colour = behind ?: MaterialTheme.colorScheme.background
    val height = remember { IntArray(1) }
    reach.Register { height[0] }
    TheActions(
        Modifier
            .layout { measurable, constraints ->
                val actions = measurable.measure(constraints)
                height[0] = actions.height
                layout(actions.width, actions.height) { actions.place(0, -reach.above(index, actions.height)) }
            }
            .drawBehind { if (reach.goneBy(index, size.height.roundToInt()) > 0) drawRect(colour) }
            .pointerInput(Unit) {},
        content,
    )
}

internal const val LIST_ACTIONS_TAG = "list-actions"
private const val ROOM_OF = 4
private const val ROOM_TAKEN = 3
