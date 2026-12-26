@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import com.dewijones92.totum.kids.Cake
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Line
import com.dewijones92.totum.theme.KidsCream
import com.dewijones92.totum.theme.KidsFlame
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsPaints
import com.dewijones92.totum.theme.KidsPlate
import com.dewijones92.totum.theme.KidsSponge
import com.dewijones92.totum.theme.KidsSun

internal class CakeShapes {
    val low = shape("M38 104H162Q180 104 180 122V156Q180 174 162 174H38Q20 174 20 156V122Q20 104 38 104Z")
    val high = shape("M58 58H142Q158 58 158 74V110H42V74Q42 58 58 58Z")
    val lowCream = shape(
        "M20 122q0-26 26-26h108q26 0 26 26q0 16-13 16t-14-10q-8 16-20 14t-14-14q-8 14-20 12t-14-14q-8 18-22 14" +
            "t-14-12q-8 10-15 8t-14-14",
    )
    val highCream = shape(
        "M42 76q0-24 24-24h68q24 0 24 24q0 12-11 12t-12-8q-8 14-18 12t-12-12q-8 12-18 10t-12-10q-6 12-18 10t-15-14",
    )
    val whole = Path().apply { listOf(low, high, lowCream, highCream).forEach(::addPath) }
    val flame = shape("M0-22Q14-4 0 6Q-14-4 0-22Z")

    private fun shape(line: String): Path = PathParser().parsePathString(line).toPath()
}

internal class CakePictures(val shapes: CakeShapes, val toppings: Map<String, ImageBitmap?>)

@Composable
internal fun rememberCakePictures(): CakePictures {
    val shapes = remember { CakeShapes() }
    val toppings = TOPPINGS.associateWith { rememberPicture(it) }
    return remember(toppings) { CakePictures(shapes, toppings) }
}

@Composable
internal fun CakeOnAPlate(
    cake: Cake,
    modifier: Modifier = Modifier,
    candles: List<Int> = emptyList(),
    lit: (Int) -> Boolean = { false },
) {
    val pictures = rememberCakePictures()
    Spacer(modifier.graphicsLayer().drawBehind { cake(cake, pictures, candles, lit) })
}

internal fun DrawScope.cake(cake: Cake, pictures: CakePictures, candles: List<Int>, lit: (Int) -> Boolean) {
    val unit = size.width / CAKE
    scale(unit, unit, Offset.Zero) {
        drawOval(KidsLight, Offset(2f, 163f), Size(196f, 30f))
        drawOval(KidsPlate, Offset(8f, 163f), Size(184f, 24f))
        if (!cake.baked) return@scale
        repeat(cake.candles) { nth ->
            candle(candleAt(nth, cake.candles), KidsPaints[(candles.getOrNull(nth) ?: nth) % 4])
        }
        val shapes = pictures.shapes
        drawPath(shapes.high, KidsSponge[1])
        drawPath(shapes.low, KidsSponge[0])
        drawPath(shapes.lowCream, KidsCream[0])
        drawPath(shapes.highCream, KidsCream[1])
        clipPath(shapes.whole) { cake.lines.forEach { line -> icing(line) } }
        repeat(cake.candles) { nth -> if (lit(nth)) flame(candleAt(nth, cake.candles), shapes.flame) }
        cake.toppings.forEach { topping ->
            pictures.toppings[topping.drawn]?.let {
                picture(it, Offset(topping.at.x * CAKE, topping.at.y * CAKE + 15f), 30f)
            }
        }
    }
}

private fun DrawScope.icing(line: Line) {
    val colour = KidsPaints[ICINGS.indexOf(line.colour.value).coerceAtLeast(0)]
    val dots = line.dots.map { Offset(it.x * CAKE, it.y * CAKE) }
    if (dots.size == 1) return drawCircle(colour, ICING_WIDE / 2, dots.single())
    val way = Path().apply {
        moveTo(dots.first().x, dots.first().y)
        dots.zipWithNext { from, to -> quadraticTo(from.x, from.y, (from.x + to.x) / 2, (from.y + to.y) / 2) }
        lineTo(dots.last().x, dots.last().y)
    }
    drawPath(way, colour, style = Stroke(ICING_WIDE, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.candle(foot: Offset, colour: Color) =
    drawRoundRect(colour, foot - Offset(4.5f, 40f), Size(9f, 46f), CornerRadius(3f))

private fun DrawScope.flame(foot: Offset, shape: Path) {
    drawCircle(KidsSun, 15f, foot - Offset(0f, 50f), alpha = 0.35f)
    translate(foot.x, foot.y - 42f) { drawPath(shape, KidsFlame) }
}

internal fun candleAt(nth: Int, of: Int): Offset = Offset(CAKE / 2 + (nth - (of - 1) / 2f) * 20f, 56f)

internal fun flameAt(nth: Int, of: Int): Dot = candleAt(nth, of).let { Dot(it.x / CAKE, (it.y - 50f) / CAKE) }

internal const val CAKE = 200f
private const val ICING_WIDE = 9f
internal val ICINGS = listOf("red", "yellow", "green", "blue", "white")
internal val TOPPINGS = listOf("🍓", "🍒", "🫐", "🍇", "⭐")
