package com.dewijones92.totum.kids

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.createBitmap

internal const val MADE_UP_NAME = "Pippin"

internal fun drawnFace(wide: Int = 900, high: Int = 1200): Bitmap = createBitmap(wide, high).also { photo ->
    val canvas = Canvas(photo)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val unit = wide / 9f
    val middle = wide / 2f
    fun dot(x: Float, y: Float, round: Float, colour: Int) {
        paint.color = colour
        canvas.drawCircle(middle + x * unit, high / 2f + y * unit, round * unit, paint)
    }
    canvas.drawColor(Color.rgb(120, 190, 230))
    dot(0f, -0.4f, 3.3f, Color.rgb(150, 85, 45))
    dot(0f, 0f, 3f, Color.rgb(250, 210, 170))
    listOf(-1.1f, 1.1f).forEach { side ->
        dot(side, -0.4f, 0.35f, Color.rgb(50, 40, 60))
        dot(side * 1.5f, 0.7f, 0.5f, Color.rgb(245, 160, 150))
    }
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = unit * 0.25f
    paint.color = Color.rgb(190, 70, 80)
    val mouth = RectF(middle - unit, high / 2f - unit * 0.2f, middle + unit, high / 2f + unit * 1.5f)
    canvas.drawArc(mouth, 20f, 140f, false, paint)
}

internal fun aDriver(): DriverSeen {
    val photo = drawnFace()
    return DriverSeen(Driver(MADE_UP_NAME).photographed(), photo.cutTo(Cut(photo.width, photo.height)))
}
