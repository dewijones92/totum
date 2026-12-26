@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.dewijones92.totum.theme.KidsCarrot
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsStalk
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsTrunk
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

private val PUFFS = listOf(
    Triple(0f, 0f, 0.42f),
    Triple(0.45f, -0.2f, 0.5f),
    Triple(0.95f, -0.05f, 0.4f),
    Triple(1.3f, 0.08f, 0.28f),
    Triple(-0.35f, 0.1f, 0.26f),
)

internal fun cloudPath(): Path = Path().apply {
    PUFFS.forEach { (x, y, r) -> addOval(Rect(Offset(x, y), r)) }
    addRoundRect(RoundRect(-0.35f, 0.05f, 1.3f, 0.36f, CornerRadius(0.15f)))
}

internal class Ridge(private val level: Float, private val swell: Float, waves: Float, private val phase: Float) {
    private val turn = waves * PI.toFloat()

    fun heightAt(x: Float): Float =
        level + swell * (sin(x * turn + phase) + 0.3f * sin(x * turn * 2.3f + phase * 2f))

    fun path(size: Size, beyond: Float = 0f): Path = Path().apply {
        val steps = ceil(STEPS * (1f + 2f * beyond)).toInt()
        moveTo(-beyond * size.width, size.height)
        for (step in 0..steps) {
            val x = -beyond + (1f + 2f * beyond) * step / steps
            lineTo(x * size.width, heightAt(x) * size.height)
        }
        lineTo((1f + beyond) * size.width, size.height)
        close()
    }

    fun top(size: Size): Float = (level - swell) * size.height

    private companion object {
        const val STEPS = 48
    }
}

internal fun starPath(): Path = Path().apply {
    repeat(10) { point ->
        val angle = -PI.toFloat() / 2 + point * PI.toFloat() / 5
        val reach = if (point % 2 == 0) 1f else 0.52f
        val at = Offset(cos(angle) * reach, sin(angle) * reach)
        if (point == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y)
    }
    close()
}

internal fun DrawScope.placed(path: Path, at: Offset, scale: Float, colour: Color, alpha: Float = 1f) =
    withTransform({
        translate(at.x, at.y)
        scale(scale, scale, Offset.Zero)
    }) { drawPath(path, colour, alpha) }

internal fun DrawScope.tree(at: Offset, tall: Float, leaf: List<Color>) = translate(at.x, at.y) {
    drawRoundRect(
        color = KidsTrunk,
        topLeft = Offset(-tall * 0.07f, -tall * 0.45f),
        size = Size(tall * 0.14f, tall * 0.5f),
        cornerRadius = CornerRadius(tall * 0.05f),
    )
    listOf(Triple(0f, -0.8f, 0.38f), Triple(-0.24f, -0.58f, 0.3f), Triple(0.24f, -0.58f, 0.3f)).forEach { (x, y, r) ->
        val middle = Offset(x * tall, y * tall)
        val lit = middle - Offset(r * tall * 0.35f, r * tall * 0.4f)
        drawCircle(Brush.radialGradient(leaf, center = lit, radius = r * tall * 1.5f), r * tall, middle)
    }
}

internal fun DrawScope.snowman(at: Offset, tall: Float, snow: List<Color>) = translate(at.x, at.y) {
    listOf(Triple(-0.26f, 0.29f, 0.42f), Triple(-0.72f, 0.2f, 0.3f)).forEach { (y, r, shine) ->
        val middle = Offset(0f, y * tall)
        val lit = middle - Offset(r * tall * 0.3f, r * tall * 0.4f)
        drawCircle(Brush.radialGradient(snow, center = lit, radius = shine * tall * 1.6f), r * tall, middle)
    }
    listOf(-0.07f, 0.07f).forEach { x -> drawCircle(KidsInk, tall * 0.022f, Offset(x * tall, -0.77f * tall)) }
    listOf(-0.4f, -0.26f).forEach { y -> drawCircle(KidsInk, tall * 0.022f, Offset(0f, y * tall)) }
    val nose = Path().apply {
        moveTo(0f, -0.73f * tall)
        lineTo(-0.2f * tall, -0.69f * tall)
        lineTo(0f, -0.66f * tall)
        close()
    }
    drawPath(nose, KidsCarrot)
}

internal fun DrawScope.flower(at: Offset, tall: Float, petal: Color, sway: Float) = translate(at.x, at.y) {
    rotate(sway, Offset.Zero) {
        drawLine(KidsStalk, Offset.Zero, Offset(0f, -tall), strokeWidth = tall * 0.14f)
        repeat(5) { leaf ->
            val angle = leaf * 2f * PI.toFloat() / 5
            val out = Offset(cos(angle) * tall * 0.3f, -tall + sin(angle) * tall * 0.3f)
            drawCircle(petal, tall * 0.24f, out)
        }
        drawCircle(KidsSun, tall * 0.2f, Offset(0f, -tall))
    }
}

internal fun DrawScope.picture(picture: ImageBitmap, foot: Offset, side: Float) {
    if (side < 1f) return
    drawImage(
        image = picture,
        dstOffset = IntOffset((foot.x - side / 2).toInt(), (foot.y - side).toInt()),
        dstSize = IntSize(side.toInt(), side.toInt()),
        filterQuality = FilterQuality.Medium,
    )
}

internal fun unitOf(size: Size) = minOf(size.width, size.height * 0.62f)
