@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.theme.KidsSpoon
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun StirredByHand(
    board: Board,
    rim: Rect,
    step: Any,
    enough: Float,
    onStir: (at: Dot, middle: Dot) -> Unit,
    onLift: () -> Unit,
    content: @Composable BoxScope.(turned: Float) -> Unit,
) {
    var turned by remember { mutableFloatStateOf(0f) }
    val middle = rim.center
    val scope = rememberCoroutineScope()
    val stirred by rememberUpdatedState(onStir)
    val lifted by rememberUpdatedState(onLift)
    fun stir(at: Offset) {
        turned = atan2(at.y - middle.y, at.x - middle.x)
        stirred(Dot(at.x, at.y), Dot(middle.x, middle.y))
    }
    fun stirTo(turns: Float) {
        val angle = turns * 2 * PI.toFloat()
        stir(middle + Offset(cos(angle), sin(angle)) * rim.width * 0.4f)
    }
    var stirs by remember { mutableStateOf(false) }
    fun stirItAll() {
        if (stirs) return
        stirs = true
        scope.launch {
            var now = 0f
            stirTo(now)
            val takes = tween<Float>((enough * A_TURN_MS).toInt(), easing = LinearEasing)
            Animatable(0f).animateTo(enough + A_BIT_OF_A_TURN, takes) {
                while (now < value) {
                    now = minOf(now + A_BIT_OF_A_TURN, value)
                    stirTo(now)
                }
            }
        }
    }
    val spoken = stringResource(R.string.kids_stir)
    Box(
        Modifier.fillMaxSize().testTag(KIDS_BOWL_TAG).spokenButton(spoken) { stirItAll() }.pointerInput(board) {
            awaitEachGesture {
                val down = awaitFirstDown()
                stir(down.position)
                drag(down.id) { stir(it.position) }
                lifted()
            }
        },
    ) {
        content(turned)
        val at = board.dot(middle)
        val across = rim.width * 0.484f / board.wide
        val around = with(LocalDensity.current) { Ringed(at, rim.width.toDp(), rim.height.toDp(), stands = false) }
        Helping(step, board, Dot(at.x - across, at.y), Dot(at.x + across, at.y), Act.STIR, around) { stirItAll() }
    }
}

internal fun DrawScope.spoon(middle: Offset, round: Size, turned: Float) {
    val tip = middle + Offset(cos(turned) * round.width * 0.32f, sin(turned) * round.height * 0.3f)
    val handle = tip + Offset(size.width * 0.12f, -size.height * 0.4f)
    drawLine(KidsSpoon, tip, handle, size.width * 0.05f, StrokeCap.Round)
}

internal const val KIDS_BOWL_TAG = "kids-bowl"
private const val A_TURN_MS = 1_667
private const val A_BIT_OF_A_TURN = 0.1f
