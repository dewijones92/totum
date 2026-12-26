@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.GuitarString
import com.dewijones92.totum.kids.PianoKey
import com.dewijones92.totum.kids.Playing
import com.dewijones92.totum.theme.KidsGold
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsRainbow
import com.dewijones92.totum.theme.KidsSpoon
import com.dewijones92.totum.theme.KidsToy
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sin

private class BandPlan(board: Board) {
    val key = Size(minOf(board.wide / PianoKey.entries.size, board.side * 0.26f), board.high * 0.3f)
    val keys = Offset((board.wide - key.width * PianoKey.entries.size) / 2, board.high * 0.69f)
    val guitar = Size(key.width * PianoKey.entries.size, board.high * 0.17f)
    val strings = Offset(keys.x, board.high * 0.49f)

    fun middle(of: PianoKey) = Offset(keys.x + (of.ordinal + 0.5f) * key.width, keys.y + key.height * 0.5f)
}

@Composable
internal fun Band(
    board: Board,
    playing: Playing,
    clock: FloatState,
    onString: (GuitarString) -> Unit,
    onKey: (PianoKey) -> Unit,
) {
    val plan = remember(board) { BandPlan(board) }
    var byItself by remember { mutableStateOf(false) }
    val press by rememberUpdatedState(onKey)
    val now by rememberUpdatedState(playing)
    LaunchedEffect(byItself) {
        while (byItself) {
            press(now.asked ?: break)
            delay(BEAT_MS)
        }
    }
    Guitar(plan, onString)
    PianoKey.entries.forEach { each ->
        key(each) {
            Key(each, plan, each == playing.asked, clock) {
                byItself = false
                onKey(each)
            }
        }
    }
    playing.asked?.takeUnless { byItself }?.let { asked ->
        val at = board.dot(plan.middle(asked))
        Helping(playing.played, board, Dot(at.x, at.y - 0.16f), at) { byItself = true }
    }
}

@Composable
private fun Key(key: PianoKey, plan: BandPlan, asked: Boolean, clock: FloatState, onPress: () -> Unit) {
    val spoken = stringResource(R.string.kids_piano_key, key.ordinal + 1)
    val touches = remember { MutableInteractionSource() }
    val down by touches.collectIsPressedAsState()
    val star = remember { starPath() }
    val (wide, high) = with(LocalDensity.current) { plan.key.width.toDp() to plan.key.height.toDp() }
    val corner = IntOffset((plan.keys.x + key.ordinal * plan.key.width).roundToInt(), plan.keys.y.roundToInt())
    Spacer(
        Modifier
            .offset { corner }
            .size(wide, high)
            .testTag("$KIDS_KEY_TAG${key.name.lowercase()}")
            .semantics { contentDescription = spoken }
            .clickable(touches, indication = null, role = Role.Button, onClick = onPress)
            .graphicsLayer {
                val hops = if (asked) sin(clock.floatValue * 5f) else 0f
                translationY = if (down) size.height * 0.03f else -size.height * 0.03f * (hops + 1f)
            }
            .drawBehind {
                pianoKey(key, down)
                if (asked) placed(star, Offset(center.x, size.height * 0.3f), size.width * 0.3f, KidsGold)
            },
    )
}

private fun DrawScope.pianoKey(key: PianoKey, down: Boolean) {
    val gap = size.width * 0.04f
    val round = CornerRadius(size.width * 0.16f)
    val body = Size(size.width - gap * 2, size.height * 0.97f)
    drawRoundRect(KidsInk, Offset(gap, size.height * 0.03f), body, round, alpha = 0.25f)
    drawRoundRect(KidsLight, Offset(gap, 0f), body, round)
    val foot = Offset(gap, body.height * 0.62f)
    val colour = KidsRainbow[key.ordinal]
    drawRoundRect(colour, foot, Size(body.width, body.height * 0.38f), round, alpha = if (down) 1f else 0.85f)
    repeat(key.ordinal + 1) { nth ->
        val across = center.x + (nth - key.ordinal / 2f) * size.width * 0.14f
        drawCircle(KidsInk, size.width * 0.045f, Offset(across, body.height * 0.81f), alpha = 0.7f)
    }
}

@Composable
private fun Guitar(plan: BandPlan, onString: (GuitarString) -> Unit) {
    val spoken = stringResource(R.string.kids_guitar)
    val plays by rememberUpdatedState(onString)
    val (wide, high) = with(LocalDensity.current) { plan.guitar.width.toDp() to plan.guitar.height.toDp() }
    Spacer(
        Modifier
            .offset { IntOffset(plan.strings.x.roundToInt(), plan.strings.y.roundToInt()) }
            .size(wide, high)
            .testTag(KIDS_GUITAR_TAG)
            .semantics {
                contentDescription = spoken
                role = Role.Button
                onClick {
                    plays(GuitarString.HIGH)
                    true
                }
            }
            .pointerInput(plan) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var last = stringAt(down.position.y, plan.guitar.height)
                    plays(last)
                    drag(down.id) {
                        val here = stringAt(it.position.y, plan.guitar.height)
                        if (here != last) plays(here)
                        last = here
                    }
                }
            }
            .drawBehind { guitar() },
    )
}

private fun stringAt(y: Float, high: Float): GuitarString {
    val nth = (y / high * GuitarString.entries.size).toInt()
    return GuitarString.entries[nth.coerceIn(GuitarString.entries.indices)]
}

private fun DrawScope.guitar() {
    val high = size.height
    drawRoundRect(
        KidsSpoon,
        Offset(size.width * 0.4f, high * 0.22f),
        Size(size.width * 0.6f, high * 0.56f),
        CornerRadius(high * 0.1f),
    )
    drawOval(KidsToy, Offset(size.width * 0.2f, high * 0.06f), Size(size.width * 0.34f, high * 0.88f))
    drawOval(KidsToy, Offset(0f, 0f), Size(size.width * 0.36f, high))
    drawCircle(KidsInk, high * 0.2f, Offset(size.width * 0.34f, high / 2))
    GuitarString.entries.forEach { string ->
        val y = high * (0.3f + 0.4f * string.ordinal / (GuitarString.entries.size - 1))
        drawLine(KidsLight, Offset(size.width * 0.08f, y), Offset(size.width * 0.98f, y), high * 0.03f)
    }
}

internal const val KIDS_KEY_TAG = "kids-key-"
internal const val KIDS_GUITAR_TAG = "kids-guitar"
