@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Rubbing

@Composable
internal fun BoxScope.Wiped(
    board: Board,
    spots: List<Dot>,
    reach: Float,
    tag: String,
    modifier: Modifier = Modifier,
    onFinger: (Offset) -> Unit = {},
    onRub: (Int, Float) -> Unit,
) {
    val rub by rememberUpdatedState(onRub)
    val holds by rememberUpdatedState(onFinger)
    fun wipe(at: Offset, by: Float) {
        holds(at)
        spots.forEachIndexed { nth, spot ->
            if ((board.spot(spot) - at).getDistance() < reach) rub(nth, by / reach)
        }
    }
    Box(
        modifier.matchParentSize().testTag(tag).pointerInput(board, spots) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var last = down.position
                wipe(last, reach * A_TOUCH)
                drag(down.id) { finger ->
                    wipe(finger.position, (finger.position - last).getDistance())
                    last = finger.position
                }
            }
        },
    )
}

internal class RubLook(
    val act: Act,
    val tag: String,
    val spoken: String,
    val reach: Float,
    val tool: (@Composable (at: () -> Offset) -> Unit)? = null,
)

@Composable
internal fun BoxScope.Rubs(
    board: Board,
    spots: List<Dot>,
    look: RubLook,
    rubbing: () -> Rubbing,
    onRub: (Rubbing) -> Unit,
    onClean: (Int, Rubbing) -> Unit,
) {
    val practice = LocalPractice.current
    fun now(nth: Int, next: Rubbing) {
        val before = rubbing()
        if (next == before) return
        onRub(next)
        if (next.done) practice.done(look.act)
        if (nth in next.clean) onClean(nth, next)
    }
    var finger by remember { mutableStateOf<Offset?>(null) }
    fun allOf(nth: Int) = now(nth, rubbing().allOf(nth))
    if (!rubbing().done) {
        Wiped(
            board = board,
            spots = spots,
            reach = look.reach * board.side,
            tag = look.tag,
            modifier = Modifier.semantics {
                contentDescription = look.spoken
                role = Role.Button
                onClick {
                    rubbing().asked?.let(::allOf)
                    true
                }
            },
            onFinger = { finger = it },
        ) { nth, by -> now(nth, rubbing().rub(nth, by)) }
    }
    val waits = board.spot(spots[rubbing().asked ?: spots.lastIndex]) + Offset(1f, 1f) * (look.reach * board.side)
    look.tool?.invoke { finger ?: waits }
    val asked = rubbing().asked ?: return
    val at = spots[asked]
    val aside = look.reach * 0.7f * board.side / board.wide
    Helping(
        step = asked,
        board = board,
        from = Dot(at.x - aside, at.y),
        to = Dot(at.x + aside, at.y),
        act = look.act,
        around = Ringed(at, board.share(look.reach * 2), stands = false),
    ) { allOf(asked) }
}

internal const val RUBBED_ENOUGH = 2.4f
private const val A_TOUCH = 0.45f
