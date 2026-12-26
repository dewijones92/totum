@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.dewijones92.totum.kids.mango.Mango

internal const val MANGO_DRAWN = "mango"

internal fun mangoPicture(side: Int): ImageBitmap {
    val wide = side.toFloat()
    val picture = ImageBitmap(side, side)
    val mango = Mango(still = true).apply { moves(nowMs = 0) }
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(picture), Size(wide, wide)) {
        standing(Offset(wide * 0.4f, wide * 0.88f), wide) { MangoPen().on(this) { mango.draw(this, nowMs = 0) } }
    }
    return picture
}
