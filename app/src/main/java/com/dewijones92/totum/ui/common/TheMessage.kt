package com.dewijones92.totum.ui.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.tell.MessageButton
import com.dewijones92.totum.tell.MessagePlace
import com.dewijones92.totum.tell.Teller
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val MESSAGE_TAG = "message"

/** This window as a place for the messages of [teller], for as long as it is on screen and [open]. */
@Composable
internal fun rememberMessagePlace(teller: Teller, open: Boolean = true): MessagePlace {
    val place = remember(teller) { MessagePlace() }
    val focused = LocalWindowInfo.current.isWindowFocused
    DisposableEffect(teller, place) { onDispose { teller.focus(place, false) } }
    LaunchedEffect(teller, place, focused) { teller.focus(place, focused) }
    LifecycleStartEffect(teller, place, open) {
        if (open) teller.enter(place)
        onStopOrDispose { teller.leave(place) }
    }
    return place
}

/** How much the controls at the bottom of a full screen take while they show, so that a message stays above them. */
internal class RoomForControls {
    var height by mutableStateOf(0.dp)
}

internal val LocalRoomForControls = staticCompositionLocalOf<RoomForControls?> { null }

@Composable
internal fun KeepMessagesAbove(controls: Dp, shown: Boolean) {
    val room = LocalRoomForControls.current ?: return
    DisposableEffect(room, controls, shown) {
        room.height = if (shown) controls else 0.dp
        onDispose { room.height = 0.dp }
    }
}

/**
 * The bar that [place] shows its messages on: every word, above the keyboard, and put away by a swipe to either side.
 * It takes the touches on itself only, not those beside it.
 */
@Composable
internal fun MessageBar(teller: Teller, place: MessagePlace, modifier: Modifier = Modifier) {
    val showing by teller.showing.collectAsStateWithLifecycle()
    val room by animateDpAsState(LocalRoomForControls.current?.height ?: 0.dp, label = "room for the controls")
    AnimatedContent(
        targetState = showing?.takeIf { it.place === place },
        transitionSpec = { fadeIn() togetherWith fadeOut() using null },
        contentAlignment = Alignment.BottomCenter,
        contentKey = { it?.id },
        label = "message",
        modifier = modifier.padding(bottom = room).aboveTheKeyboard(),
    ) { shown ->
        if (shown != null) {
            TheMessage(
                shown.message,
                onButton = { teller.buttonTapped(shown) },
                onSecondaryButton = { teller.secondaryButtonTapped(shown) },
                onAway = { teller.putAway(shown) },
            )
        }
    }
}

/**
 * Material's own Snackbar keeps its distance from the last line of its text, wherever that is: once the text scrolls,
 * that line lies far below the bar, and the bar grew over the whole screen to make room for it. So this is a layout of
 * our own, in Material's colours and shape.
 */
@Composable
private fun TheMessage(
    message: Message,
    onButton: () -> Unit,
    onSecondaryButton: () -> Unit,
    onAway: () -> Unit,
) {
    Surface(
        shape = SnackbarDefaults.shape,
        color = SnackbarDefaults.color,
        contentColor = SnackbarDefaults.contentColor,
        shadowElevation = 6.dp,
        modifier = Modifier
            .padding(12.dp)
            .widthIn(max = WIDEST)
            .fillMaxWidth()
            .swipedAway(onAway)
            .semantics {
                // A new pane is what a screen reader reads out by itself, as it does a toast.
                paneTitle = message.words
                dismiss {
                    onAway()
                    true
                }
            }
            .testTag(MESSAGE_TAG),
    ) {
        val stackButtons = LocalDensity.current.fontScale >= BUTTON_BELOW_FROM || message.secondaryButton != null
        if (stackButtons) {
            Column {
                Words(message.words)
                MessageButtons(message.button, message.secondaryButton, onButton, onSecondaryButton)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Words(message.words, Modifier.weight(1f))
                message.button?.let { ButtonOf(it, onButton) }
            }
        }
    }
}

@Composable
private fun MessageButtons(
    primary: MessageButton?,
    secondary: MessageButton?,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit,
) {
    if (primary == null && secondary == null) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        primary?.let { ButtonOf(it, onPrimary) }
        secondary?.let { ButtonOf(it, onSecondary) }
    }
}

@Composable
private fun Words(words: String, modifier: Modifier = Modifier) = Text(
    words,
    style = MaterialTheme.typography.bodyMedium,
    modifier = modifier
        .padding(horizontal = 16.dp, vertical = 14.dp)
        .heightIn(max = halfOfWhatIsFree())
        .verticalScroll(rememberScrollState()),
)

@Composable
private fun ButtonOf(button: MessageButton, onTap: () -> Unit, modifier: Modifier = Modifier) = TextButton(
    onTap,
    modifier.padding(end = 8.dp),
    colors = ButtonDefaults.textButtonColors(contentColor = SnackbarDefaults.actionColor),
) { Text(button.label) }

/** Half of the window above the keyboard: a very long message scrolls in it, and its button stays in sight. */
@Composable
private fun halfOfWhatIsFree(): Dp {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize.height
    val keyboard = WindowInsets.ime.getBottom(density)
    return with(density) { ((window - keyboard) / 2).toDp() }.coerceAtLeast(LOWEST)
}

@Composable
private fun Modifier.swipedAway(onAway: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val aside = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(0) }
    val fast = with(LocalDensity.current) { FAST_PER_SECOND.toPx() }
    return onSizeChanged { width = it.width }
        .absoluteOffset { IntOffset(aside.value.roundToInt(), 0) }
        .draggable(
            state = rememberDraggableState { moved -> scope.launch { aside.snapTo(aside.value + moved) } },
            orientation = Orientation.Horizontal,
            onDragStopped = { velocity ->
                val away = abs(aside.value) > width * FAR || abs(velocity) > fast
                if (away) {
                    val side = if ((if (abs(velocity) > fast) velocity else aside.value) < 0) -1 else 1
                    aside.animateTo(side * width * 2f)
                    onAway()
                } else {
                    aside.animateTo(0f)
                }
            },
        )
}

/** The page is not made smaller for the keyboard, which lies over its bottom, bar and all: so the bar moves up. */
@Composable
private fun Modifier.aboveTheKeyboard(): Modifier {
    val keyboard = WindowInsets.ime
    val window = LocalWindowInfo.current.containerSize.height
    var below by remember { mutableIntStateOf(0) }
    return onGloballyPositioned { below = window - (it.positionInWindow().y + it.size.height).roundToInt() }
        .offset { IntOffset(0, -(keyboard.getBottom(this) - below).coerceAtLeast(0)) }
}

private const val BUTTON_BELOW_FROM = 1.5f
private const val FAR = 0.35f
private val WIDEST = 600.dp
private val LOWEST = 48.dp
private val FAST_PER_SECOND = 800.dp
