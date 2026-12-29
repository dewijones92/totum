package com.dewijones92.totum.pins

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.annotation.ColorInt
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat

class HomeScreenDoor(val key: String, val label: String, val icon: IconCompat, val intent: Intent)

fun emojiPicture(emoji: String, @ColorInt behind: Int): Bitmap {
    val bitmap = createBitmap(ADAPTIVE_PX, ADAPTIVE_PX)
    val canvas = Canvas(bitmap)
    canvas.drawColor(behind)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = ADAPTIVE_PX * EMOJI_SHARE
        textAlign = Paint.Align.CENTER
    }
    val middle = ADAPTIVE_PX / 2f
    canvas.drawText(emoji, middle, middle - (paint.ascent() + paint.descent()) / 2, paint)
    return bitmap
}

private const val ADAPTIVE_PX = 324
private const val EMOJI_SHARE = 0.4f
