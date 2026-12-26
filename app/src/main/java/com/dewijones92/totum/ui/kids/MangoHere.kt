@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.mango.Bones
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.kids.mango.Mango
import com.dewijones92.totum.kids.mango.Mood
import com.dewijones92.totum.kids.mango.Wardrobe
import com.dewijones92.totum.ui.common.rememberAnimatorScale
import kotlinx.coroutines.delay

internal class Mascot(private val still: Boolean, private val clock: FloatState, private val squeaks: (Mood) -> Unit) {
    private val mango = Mango(still)
    private val pen = MangoPen()
    private val began = SystemClock.uptimeMillis()
    var felt by mutableIntStateOf(0)
        private set
    var redrawn by mutableIntStateOf(0)

    private fun nowMs(): Long =
        if (still) SystemClock.uptimeMillis() - began else (clock.floatValue * MS).toLong()

    fun feels(what: Happening) {
        val now = nowMs()
        mango.feels(what, now)
        said(mango.mood(now))
    }

    fun touched(at: Dot) {
        val now = nowMs()
        mango.touched(at, now)
        said(mango.mood(now))
    }

    fun looksAt(finger: Dot?) = mango.looksAt(finger)

    fun draw(page: DrawScope, wardrobe: Wardrobe, tiny: Boolean) {
        val now = nowMs()
        mango.moves(now)
        pen.on(page) { mango.draw(this, now, wardrobe, tiny) }
    }

    private fun said(mood: Mood) {
        felt++
        Diag.log(KidsCorner.TAG, "Mango is ${mood::class.simpleName?.lowercase()} now")
        squeaks(mood)
    }

    private companion object {
        const val MS = 1_000f
    }
}

@Composable
internal fun rememberMascot(clock: FloatState, squeaks: (Mood) -> Unit = {}): Mascot {
    val still = rememberAnimatorScale() == 0f
    val mascot = remember(still, clock) { Mascot(still, clock, squeaks) }
    if (still) {
        LaunchedEffect(mascot, mascot.felt) {
            delay(LONGEST_MOOD_MS)
            mascot.redrawn++
        }
    }
    return mascot
}

@Composable
internal fun MangoHere(
    mascot: Mascot,
    clock: FloatState,
    spoken: String,
    modifier: Modifier = Modifier,
    wardrobe: Wardrobe = Wardrobe(),
    tiny: Boolean = false,
    onTouch: (() -> Unit)? = null,
) = Spacer(
    modifier
        .aspectRatio(Bones.WIDE / Bones.HIGH)
        .testTag(KIDS_MANGO_TAG)
        .semantics { contentDescription = spoken }
        .then(if (onTouch == null) Modifier else Modifier.tickled(mascot, onTouch))
        .graphicsLayer()
        .drawBehind {
            clock.floatValue
            mascot.felt + mascot.redrawn
            val scale = size.width / Bones.WIDE
            withTransform({
                translate(size.width * FOOT_X, size.height * FOOT_Y)
                scale(scale, scale, Offset.Zero)
            }) { mascot.draw(this, wardrobe, tiny) }
        },
)

private fun Modifier.tickled(mascot: Mascot, onTouch: () -> Unit): Modifier = semantics {
    role = Role.Button
    onClick {
        onTouch()
        true
    }
}.pointerInput(mascot) {
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        mascot.touched(down.position.onMango(Size(size.width.toFloat(), size.height.toFloat())))
        onTouch()
        waitForUpOrCancellation()
    }
}

private fun Offset.onMango(frame: Size): Dot {
    val scale = frame.width / Bones.WIDE
    return Dot((x - frame.width * FOOT_X) / scale, (y - frame.height * FOOT_Y) / scale)
}

internal const val KIDS_MANGO_TAG = "kids-mango"
private const val FOOT_X = 0.4f
private const val FOOT_Y = 0.94f
private const val LONGEST_MOOD_MS = 2_500L
