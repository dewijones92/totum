@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import com.dewijones92.totum.theme.KidsLanterns
import com.dewijones92.totum.theme.KidsTrunk

internal fun DrawScope.peak(foot: Offset, wide: Float, high: Float, colours: List<Color>) = translate(foot.x, foot.y) {
    val whole = Path().apply {
        moveTo(-wide / 2, 0f)
        cubicTo(-wide * 0.28f, -high * 0.35f, -wide * 0.18f, -high * 0.98f, 0f, -high)
        cubicTo(wide * 0.14f, -high * 0.98f, wide * 0.24f, -high * 0.4f, wide / 2, 0f)
        close()
    }
    val shade = Path().apply {
        moveTo(0f, -high)
        cubicTo(wide * 0.14f, -high * 0.98f, wide * 0.24f, -high * 0.4f, wide / 2, 0f)
        lineTo(wide * 0.1f, 0f)
        cubicTo(wide * 0.16f, -high * 0.3f, -wide * 0.02f, -high * 0.6f, 0f, -high)
        close()
    }
    drawPath(whole, colours.first())
    drawPath(shade, colours.last())
}

internal fun DrawScope.lanterns(from: Offset, to: Offset, hangs: Float, many: Int, side: Float) {
    val lowest = Offset((from.x + to.x) / 2, (from.y + to.y) / 2 + hangs)
    val string = Path().apply {
        moveTo(from.x, from.y)
        quadraticTo(lowest.x, lowest.y, to.x, to.y)
    }
    drawPath(string, KidsTrunk, style = Stroke(side * 0.1f))
    repeat(many) { nth ->
        val along = (nth + 0.5f) / many
        val back = 1f - along
        val at = from * (back * back) + lowest * (2f * along * back) + to * (along * along)
        val middle = at + Offset(0f, side * 0.6f)
        val colour = KidsLanterns[nth % KidsLanterns.size]
        drawCircle(colour, side * 0.8f, middle, alpha = 0.22f)
        drawRect(KidsTrunk, at - Offset(side * 0.16f, 0f), Size(side * 0.32f, side * 0.16f))
        drawOval(colour, middle - Offset(side * 0.5f, side * 0.46f), Size(side, side * 0.92f))
        drawLine(colour, middle + Offset(0f, side * 0.4f), middle + Offset(0f, side * 0.72f), side * 0.1f)
    }
}
