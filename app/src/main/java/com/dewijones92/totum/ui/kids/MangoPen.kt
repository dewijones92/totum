@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.dewijones92.totum.kids.mango.Paint
import com.dewijones92.totum.kids.mango.Pen
import com.dewijones92.totum.theme.KidsBlush
import com.dewijones92.totum.theme.KidsBrow
import com.dewijones92.totum.theme.KidsCap
import com.dewijones92.totum.theme.KidsFur
import com.dewijones92.totum.theme.KidsGlass
import com.dewijones92.totum.theme.KidsGold
import com.dewijones92.totum.theme.KidsHoney
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsLook
import com.dewijones92.totum.theme.KidsMouth
import com.dewijones92.totum.theme.KidsMuzzle
import com.dewijones92.totum.theme.KidsPebble
import com.dewijones92.totum.theme.KidsScarf
import com.dewijones92.totum.theme.KidsStraw
import com.dewijones92.totum.theme.KidsToy

internal class MangoPen : Pen {
    private val path = Path()
    private val strokes = HashMap<Float, Stroke>()
    private var page: DrawScope? = null

    fun on(page: DrawScope, draw: MangoPen.() -> Unit) {
        this.page = page
        draw()
        this.page = null
    }

    override fun from(x: Float, y: Float) {
        path.rewind()
        path.moveTo(x, y)
    }

    override fun to(x: Float, y: Float) = path.lineTo(x, y)

    override fun bend(byX: Float, byY: Float, x: Float, y: Float) = path.quadraticTo(byX, byY, x, y)

    override fun fill(paint: Paint, alpha: Float) {
        path.close()
        page?.drawPath(path, PAINTS.getValue(paint), alpha)
    }

    override fun stroke(paint: Paint, wide: Float, alpha: Float) {
        val stroke = strokes.getOrPut(wide) { Stroke(wide, cap = StrokeCap.Round, join = StrokeJoin.Round) }
        page?.drawPath(path, PAINTS.getValue(paint), alpha, stroke)
    }

    override fun oval(x: Float, y: Float, wide: Float, high: Float, paint: Paint, alpha: Float) {
        page?.drawOval(PAINTS.getValue(paint), Offset(x - wide, y - high), Size(wide * 2, high * 2), alpha)
    }

    override fun around(x: Float, y: Float, turned: Float, wide: Float, high: Float, draw: () -> Unit) {
        page?.withTransform({
            translate(x, y)
            rotate(turned, Offset.Zero)
            scale(wide, high, Offset.Zero)
        }) { draw() }
    }
}

private fun lit(colours: List<Color>, at: Offset, far: Float) = Brush.radialGradient(colours, at, far)

private val PAINTS: Map<Paint, Brush> = mapOf(
    Paint.HONEY to lit(KidsHoney, Offset(-26f, -40f), 150f),
    Paint.CREAM to lit(KidsMuzzle, Offset(-8f, -20f), 130f),
    Paint.FUR to SolidColor(KidsFur[0]),
    Paint.TIP to SolidColor(KidsFur[1]),
    Paint.ARM to SolidColor(KidsFur[2]),
    Paint.BROW to SolidColor(KidsBrow),
    Paint.INK to SolidColor(KidsLook),
    Paint.WHITE to SolidColor(KidsLight),
    Paint.BLUSH to SolidColor(KidsBlush),
    Paint.MOUTH to SolidColor(KidsMouth[0]),
    Paint.TONGUE to SolidColor(KidsMouth[1]),
    Paint.LEAF to SolidColor(KidsScarf[0]),
    Paint.LEAF_LIGHT to SolidColor(KidsScarf[1]),
    Paint.LEAF_DARK to SolidColor(KidsScarf[2]),
    Paint.PEBBLE to SolidColor(KidsPebble[0]),
    Paint.PEBBLE_LIGHT to SolidColor(KidsPebble[1]),
    Paint.PEBBLE_DARK to SolidColor(KidsPebble[2]),
    Paint.CLOTH to SolidColor(KidsCap[0]),
    Paint.CLOTH_DARK to SolidColor(KidsCap[1]),
    Paint.GOLD to SolidColor(KidsGold),
    Paint.STRAW to SolidColor(KidsStraw[0]),
    Paint.STRAW_DARK to SolidColor(KidsStraw[1]),
    Paint.RED to SolidColor(KidsToy),
    Paint.GLASS to SolidColor(KidsGlass),
)
