@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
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

internal val LocalMango = compositionLocalOf<Mascot?> { null }
internal val LocalMangoIsElsewhere = compositionLocalOf { false }
internal val LocalAWayOutMayCome = compositionLocalOf { false }

internal class Mascot(private val clock: FloatState, private val squeaks: (Mood) -> Unit = {}) {
    private val mango = Mango()
    private val pen = MangoPen()
    private val began = SystemClock.uptimeMillis()
    private var place = Rect.Zero
    var boardAt = Offset.Zero
    var wardrobe by mutableStateOf(Wardrobe())
    var felt by mutableIntStateOf(0)
        private set
    var redrawn by mutableIntStateOf(0)
    var cheers = false
        private set
    var curious = false
        private set
    var still: Boolean by mango::still

    private fun nowMs(): Long =
        if (still) SystemClock.uptimeMillis() - began else (clock.floatValue * MS).toLong()

    fun feels(what: Happening) = changes { mango.feels(what, it) }

    fun touched(at: Dot) = changes { mango.touched(at, it) }

    fun stands(place: Rect) {
        this.place = place
    }

    fun shows(onTheBoard: Offset, high: Float) {
        val toTheLeft = !place.isEmpty && boardAt.x + onTheBoard.x < place.center.x
        feels(Happening.Shows(Dot(if (toTheLeft) -1f else 1f, high)))
    }

    fun looksAt(finger: Offset?) = mango.looksAt(
        finger?.takeUnless { place.isEmpty }?.let { (it - place.topLeft).onMango(place.size) },
    )

    fun draw(page: DrawScope, tiny: Boolean) {
        val now = nowMs()
        mango.moves(now)
        pen.on(page) { mango.draw(this, now, wardrobe, tiny) }
    }

    private fun changes(by: (Long) -> Unit) {
        val now = nowMs()
        val before = mango.mood(now)
        by(now)
        val mood = mango.mood(now)
        if (mood == before) return
        cheers = mood == Mood.Cheers
        curious = mood == Mood.Curious
        felt++
        if (!mood.tellsHowAChildPlays) Diag.log(KidsCorner.TAG, "Mango: $mood")
        squeaks(mood)
    }

    private companion object {
        const val MS = 1_000f
    }
}

@Composable
internal fun rememberMascot(clock: FloatState, wardrobe: Wardrobe, squeaks: (Mood) -> Unit = {}): Mascot {
    val still = rememberAnimatorScale() == 0f
    val mascot = remember(clock) { Mascot(clock, squeaks) }
    SideEffect {
        mascot.still = still
        mascot.wardrobe = wardrobe
    }
    LaunchedEffect(mascot, still, mascot.felt) {
        if (!still) return@LaunchedEffect
        delay(LONGEST_MOOD_MS)
        mascot.redrawn++
    }
    return mascot
}

@Composable
internal fun MangoHere(
    mascot: Mascot,
    clock: FloatState,
    modifier: Modifier = Modifier,
    spoken: String? = null,
    tiny: Boolean = false,
    onTouch: (() -> Unit)? = null,
) {
    DisposableEffect(mascot) { onDispose { mascot.stands(Rect.Zero) } }
    Spacer(
        modifier
            .aspectRatio(Bones.WIDE / Bones.HIGH)
            .testTag(KIDS_MANGO_TAG)
            .semantics { if (spoken != null) contentDescription = spoken }
            .onPlaced { mascot.stands(it.boundsInRoot()) }
            .then(if (onTouch == null) Modifier else Modifier.tickled(mascot, onTouch))
            .graphicsLayer()
            .drawBehind {
                clock.floatValue
                mascot.felt + mascot.redrawn
                standing(Offset(size.width * FOOT_X, size.height * FOOT_Y), size.width) { mascot.draw(this, tiny) }
            },
    )
}

internal fun DrawScope.standing(foot: Offset, wide: Float, facesLeft: Boolean = false, draw: DrawScope.() -> Unit) {
    val larger = wide / Bones.WIDE
    withTransform({
        translate(foot.x, foot.y)
        scale(if (facesLeft) -larger else larger, larger, Offset.Zero)
    }) { draw() }
}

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

private val Mood.tellsHowAChildPlays: Boolean
    get() = this == Mood.Cheers || this == Mood.Curious || this is Mood.Tickled

internal const val WITH_ROOM_TO_JUMP = 1.12f
internal const val KIDS_MANGO_TAG = "kids-mango"
private const val FOOT_X = 0.4f
private const val FOOT_Y = 0.95f
private const val LONGEST_MOOD_MS = 2_500L
