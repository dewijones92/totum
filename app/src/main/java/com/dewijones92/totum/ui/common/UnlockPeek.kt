package com.dewijones92.totum.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.delay

/**
 * What a locked picture shows while it is touched, and for [staysMs] after (ADR 298). At rest [shown] is false and
 * nothing is over the picture. [LockedSheet] or [bringsUpTheWayOut] feeds it the touches, and [UnlockIcon] draws the
 * way out.
 */
@Stable
internal class UnlockPeek(
    val hold: HoldState,
    private val tag: String,
    private val shows: String,
    val staysMs: Long = UNLOCK_STAYS_MS,
) {
    var shown by mutableStateOf(false)
        private set

    var letGoEarly by mutableStateOf(false)
        private set

    var touches by mutableIntStateOf(0)
        private set

    private var pressed by mutableStateOf(false)

    val touched: Boolean get() = pressed || hold.touched

    fun show(why: String) {
        if (!shown) {
            letGoEarly = false
            Diag.log(tag, "dewidebug locked: $shows shown for $why")
        }
        shown = true
        touches++
    }

    fun press() {
        pressed = true
        show("a touch on the locked screen")
    }

    fun release() {
        pressed = false
    }

    fun letGo() {
        letGoEarly = true
        val heldMs = (hold.fraction * UNLOCK_HOLD_MS).toInt()
        Diag.log(tag, "dewidebug unlock icon let go after about $heldMs of $UNLOCK_HOLD_MS ms: still locked")
    }

    fun wordsWereRead() {
        letGoEarly = false
    }

    fun hide() {
        shown = false
    }
}

@Composable
internal fun rememberUnlockPeek(tag: String, shows: String, staysMs: Long = UNLOCK_STAYS_MS): UnlockPeek {
    val hold = rememberHoldState()
    val peek = remember(hold, tag, shows, staysMs) { UnlockPeek(hold, tag, shows, staysMs) }
    HidesAfterTheLastTouch(peek)
    return peek
}

/** Takes every touch on the picture and does nothing with it but [UnlockPeek.show]. */
@Composable
internal fun BoxScope.LockedSheet(peek: UnlockPeek, name: String) {
    val showLabel = stringResource(R.string.locked_show_controls)
    Box(
        Modifier
            .matchParentSize()
            .testTag(LOCKED_SHEET_TAG)
            .semantics(mergeDescendants = true) {
                contentDescription = name
                onClick(showLabel) {
                    peek.show("an accessibility click on the locked screen")
                    true
                }
            }
            .pointerInput(peek) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    try {
                        peek.press()
                        swallowRestOfGesture(down)
                    } finally {
                        peek.release()
                    }
                }
            },
    )
}

/** For a screen that is played with while it is locked: every touch goes on to what is under it. */
internal fun Modifier.bringsUpTheWayOut(peek: UnlockPeek, showLabel: String): Modifier = this
    .semantics {
        onClick(showLabel) {
            peek.show("an accessibility click on the locked screen")
            true
        }
    }
    .pointerInput(peek) {
        awaitPointerEventScope {
            var touched = false
            try {
                while (true) {
                    val now = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                    if (now && !touched) peek.press()
                    if (touched && !now) peek.release()
                    touched = now
                }
            } finally {
                peek.release()
            }
        }
    }

@Composable
private fun HidesAfterTheLastTouch(peek: UnlockPeek) {
    val stays = longEnoughToAct(peek.staysMs)
    LaunchedEffect(peek, peek.shown, peek.touched, peek.touches, stays) {
        if (peek.shown && !peek.touched) {
            delay(stays)
            peek.hide()
        }
    }
}

/** Someone who listens to the screen, or needs longer to act, has asked Android for more time. */
@Composable
private fun longEnoughToAct(ms: Long): Long = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
    ms,
    containsIcons = true,
    containsText = true,
    containsControls = true,
) ?: ms

/** Where the icon stands. A [quiet] one is small and pale, and has words only for whoever touches it. */
@Immutable
internal data class UnlockLook(
    val at: Alignment,
    val away: PaddingValues,
    val iconFirst: Boolean = false,
    val quiet: Boolean = false,
)

/**
 * The one way out of a locked picture: an open padlock where the padlock that locks sits, held for [UNLOCK_HOLD_MS]
 * because a child's stray tap must not unlock. It listens only while it is [UnlockPeek.shown], so the touch that brings
 * it up is never a hold on it, also when it lands on an icon that is still fading.
 */
@Composable
internal fun BoxScope.UnlockIcon(
    peek: UnlockPeek,
    look: UnlockLook = OVER_A_FILM,
    onUnlock: (why: String) -> Unit,
) {
    AnimatedVisibility(
        visible = peek.shown,
        enter = fadeIn(),
        exit = if (look.quiet) fadeOut(tween(QUIET_FADE_MS)) else fadeOut(),
        modifier = Modifier.align(look.at),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = if (look.quiet) Alignment.Top else Alignment.Bottom,
            modifier = Modifier.padding(look.away),
        ) {
            if (look.iconFirst) UnlockButton(peek, look.quiet, onUnlock)
            if (look.quiet) WordsAreForAWhile(peek)
            if (!look.quiet || peek.hold.counting || peek.letGoEarly) {
                UnlockWords(peek, Modifier.weight(1f, fill = false).padding(vertical = 4.dp))
            }
            if (!look.iconFirst) UnlockButton(peek, look.quiet, onUnlock)
        }
    }
}

/** A child who plays on keeps the quiet icon up, and must not keep the words over the pictures with it. */
@Composable
private fun WordsAreForAWhile(peek: UnlockPeek) {
    val stay = longEnoughToAct(UNLOCK_STAYS_MS)
    LaunchedEffect(peek, peek.letGoEarly, peek.hold.counting, stay) {
        if (peek.letGoEarly && !peek.hold.counting) {
            delay(stay)
            peek.wordsWereRead()
        }
    }
}

@Composable
private fun UnlockButton(peek: UnlockPeek, quiet: Boolean, onUnlock: (why: String) -> Unit) {
    val unlockNow by rememberUpdatedState(onUnlock)
    val name = stringResource(R.string.unlock_icon)
    val listens = if (peek.shown) {
        Modifier.holdToConfirm(
            hold = peek.hold,
            holdMs = UNLOCK_HOLD_MS,
            label = name,
            onHeld = { unlockNow("a 3-second hold on the unlock icon") },
            onLetGoEarly = peek::letGo,
        )
    } else {
        Modifier
    }
    val pale = quiet && !peek.hold.counting
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(UNLOCK_ICON_SIZE)
            .testTag(UNLOCK_ICON_TAG)
            .background(Color.Black.copy(alpha = if (pale) 0f else ICON_BACKING_ALPHA), CircleShape)
            .holdRing(peek.hold, Color.White)
            .semantics(mergeDescendants = true) {
                contentDescription = name
                role = Role.Button
                onClick(name) {
                    unlockNow("the unlock icon's accessibility action, which needs no hold")
                    true
                }
            }
            .then(listens),
    ) {
        if (pale) {
            PalePadlock()
        } else {
            Icon(Icons.Filled.LockOpen, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
    }
}

/** Pale, with a dark edge: it is seen on snow and on a night sky, and draws no eye while a child plays. */
@Composable
private fun PalePadlock() {
    val padlock = rememberVectorPainter(Icons.Filled.LockOpen)
    Spacer(
        Modifier
            .size(28.dp)
            .graphicsLayer { alpha = PALE_ALPHA }
            .drawBehind {
                val edge = PALE_EDGE.toPx()
                val whole = size
                fun padlockIn(color: Color) = with(padlock) { draw(whole, colorFilter = ColorFilter.tint(color)) }
                for (x in -1..1) {
                    for (y in -1..1) {
                        translate(x * edge, y * edge) { padlockIn(Color.Black) }
                    }
                }
                padlockIn(Color.White)
            },
    )
}

@Composable
private fun UnlockWords(peek: UnlockPeek, modifier: Modifier) {
    val secondsLeft by remember(peek) { derivedStateOf { holdSecondsLeft(peek.hold.fraction, UNLOCK_HOLD_MS) } }
    val words = when {
        peek.hold.counting -> stringResource(R.string.unlock_holding, secondsLeft)
        peek.letGoEarly -> stringResource(R.string.unlock_keep_holding)
        else -> stringResource(R.string.unlock_hint)
    }
    HoldWords(words, MaterialTheme.typography.titleMedium, modifier.testTag(UNLOCK_WORDS_TAG))
}

internal const val UNLOCK_HOLD_MS = 3_000
internal const val UNLOCK_STAYS_MS = 4_000L
internal const val LOCKED_SHEET_TAG = "locked-sheet"
internal const val UNLOCK_ICON_TAG = "unlock-icon"
internal const val UNLOCK_WORDS_TAG = "unlock-words"
private const val ICON_BACKING_ALPHA = 0.8f
private const val PALE_ALPHA = 0.7f
private const val QUIET_FADE_MS = 1_500
private val PALE_EDGE = 1.dp
private val UNLOCK_ICON_SIZE = 56.dp

/** The padlock is the second 48 dp button from the end. This larger icon has the same middle: 4 dp nearer. */
private val OVER_THE_PADLOCK = 44.dp

internal val OVER_A_FILM = UnlockLook(Alignment.BottomEnd, PaddingValues(start = 16.dp, end = OVER_THE_PADLOCK))
