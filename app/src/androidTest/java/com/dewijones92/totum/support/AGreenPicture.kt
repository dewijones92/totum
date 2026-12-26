package com.dewijones92.totum.support

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream

fun aGreenPicture(): ByteArray = ByteArrayOutputStream().also { out ->
    Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        .apply { eraseColor(Color.rgb(0, 128, 64)) }
        .compress(Bitmap.CompressFormat.PNG, 100, out)
}.toByteArray()

private const val WIDTH = 320
private const val HEIGHT = 180
